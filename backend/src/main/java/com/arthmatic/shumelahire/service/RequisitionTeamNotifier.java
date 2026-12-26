package com.arthmatic.shumelahire.service;

import com.arthmatic.shumelahire.entity.Applicant;
import com.arthmatic.shumelahire.entity.Application;
import com.arthmatic.shumelahire.entity.ApplicationStatus;
import com.arthmatic.shumelahire.entity.JobPosting;
import com.arthmatic.shumelahire.entity.NotificationPriority;
import com.arthmatic.shumelahire.entity.NotificationType;
import com.arthmatic.shumelahire.entity.PipelineStage;
import com.arthmatic.shumelahire.entity.Requisition;
import com.arthmatic.shumelahire.entity.Requisition.RequisitionStatus;
import com.arthmatic.shumelahire.entity.StatusStageAlignment;
import com.arthmatic.shumelahire.entity.User;
import com.arthmatic.shumelahire.repository.RequisitionDataRepository;
import com.arthmatic.shumelahire.repository.UserDataRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.Collection;
import java.util.EnumSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Tells the HR Administrators on a requisition's team when there is work for them.
 *
 * <p>Only HR Administrators are told. Everyone else on the team is listed on the requisition and
 * gets nothing new. The role is read when the notice is sent, so someone who changes role or whose
 * account is disabled stops receiving these without being taken off the team.
 *
 * <p>A notice never fails the action that caused it: approving a requisition or moving a candidate
 * must succeed whether or not the team could be told.
 */
@Service
public class RequisitionTeamNotifier {

    private static final Logger logger = LoggerFactory.getLogger(RequisitionTeamNotifier.class);

    /** Technical Assessment sits between interview rounds but is not an interview to schedule. */
    private static final Set<PipelineStage> INTERVIEWS = EnumSet.of(
            PipelineStage.FIRST_INTERVIEW, PipelineStage.SECOND_INTERVIEW, PipelineStage.PANEL_INTERVIEW,
            PipelineStage.MANAGER_INTERVIEW, PipelineStage.FINAL_INTERVIEW);

    private static final Set<PipelineStage> CHECKS = EnumSet.of(
            PipelineStage.REFERENCE_CHECK, PipelineStage.BACKGROUND_CHECK);

    private final RequisitionDataRepository requisitionRepository;
    private final UserDataRepository userRepository;
    private final ApplicationJobPostingResolver jobPostingResolver;
    private final NotificationService notificationService;

    public RequisitionTeamNotifier(RequisitionDataRepository requisitionRepository,
                                   UserDataRepository userRepository,
                                   ApplicationJobPostingResolver jobPostingResolver,
                                   NotificationService notificationService) {
        this.requisitionRepository = requisitionRepository;
        this.userRepository = userRepository;
        this.jobPostingResolver = jobPostingResolver;
        this.notificationService = notificationService;
    }

    /** The requisition has just been approved: tell the whole team's HR Administrators. */
    public void requisitionApproved(Requisition requisition) {
        tellApproved(requisition, requisition.getTeamMemberIds());
    }

    /**
     * People have just been added to the team. Before approval they are told when it is approved,
     * because an HR Administrator cannot open a requisition until then.
     */
    public void membersAdded(Requisition requisition, Collection<String> addedIds) {
        if (requisition.getStatus() == RequisitionStatus.APPROVED) {
            tellApproved(requisition, addedIds);
        }
    }

    /** A candidate has moved from one pipeline stage to another. */
    public void candidateMoved(Application application, PipelineStage from, PipelineStage to) {
        if (from != to) {
            tellStage(application, to);
        }
    }

    /**
     * A candidate's status has changed, which may stand for a stage move.
     *
     * @param stageBefore the pipeline stage before the change. When it already fits the new status
     *                    the team was told on reaching that stage, so nothing is sent again.
     */
    public void candidateStatusChanged(Application application, PipelineStage stageBefore, ApplicationStatus newStatus) {
        // Interview Completed aligns to an interview stage too, but there is nothing left to schedule.
        if (newStatus == ApplicationStatus.INTERVIEW_COMPLETED
                || !StatusStageAlignment.needsAlignment(stageBefore, newStatus)) {
            return;
        }
        tellStage(application, StatusStageAlignment.canonicalStage(newStatus));
    }

    private void tellApproved(Requisition requisition, Collection<String> memberIds) {
        try {
            tell(memberIds, "Requisition approved: " + requisition.getJobTitle(),
                    String.format("You are on the team for %s, which is approved. You can start preparing the job posting.",
                            requisition.getJobTitle()),
                    "/requisitions/" + requisition.getId(), "Open requisition", NotificationType.TASK_ASSIGNED);
        } catch (Exception e) {
            logger.error("Could not notify the team of requisition {}: {}", requisition.getId(), e.getMessage(), e);
        }
    }

    /**
     * A candidate has just been marked preferred — register #115/#122. Tells the team's HR
     * Administrators the same way {@link #requisitionApproved} does, and separately tells the
     * requisition's own HR approver directly (not filtered through the team's HR_ADMINISTRATOR
     * check — they are accountable for the HR sign-off stage next regardless of whether they are
     * also a named team member).
     */
    public void preferredCandidateMarked(Requisition requisition, String candidateName) {
        try {
            String title = "Preferred candidate marked: " + requisition.getJobTitle();
            String message = String.format(
                    "%s has been marked as the preferred candidate for %s. Review the comparison and start the sign-off when ready.",
                    candidateName, requisition.getJobTitle());
            String url = "/requisitions/" + requisition.getId() + "/compare";
            String label = "View comparison";

            tell(requisition.getTeamMemberIds(), title, message, url, label, NotificationType.PREFERRED_CANDIDATE_MARKED);

            String hrApproverId = requisition.getHrApproverId();
            if (hrApproverId != null) {
                userRepository.findById(hrApproverId)
                        .filter(User::isEnabled)
                        .ifPresent(hrApprover -> notificationService.sendInternalNotification(
                                hrApprover.getId(), title, message, NotificationType.PREFERRED_CANDIDATE_MARKED,
                                NotificationPriority.HIGH, url, label));
            }
        } catch (Exception e) {
            logger.error("Could not notify about the preferred candidate for requisition {}: {}",
                    requisition.getId(), e.getMessage(), e);
        }
    }

    private void tellStage(Application application, PipelineStage stage) {
        boolean interview = INTERVIEWS.contains(stage);
        if (!interview && !CHECKS.contains(stage)) {
            return;
        }
        try {
            Requisition requisition = jobPostingResolver.resolve(application)
                    .map(JobPosting::getRequisitionId)
                    .flatMap(requisitionRepository::findById)
                    .orElse(null);
            if (requisition == null) {
                return;
            }
            String candidate = candidateName(application);
            String message = interview
                    ? String.format("%s moved to %s for %s. Schedule the interview.",
                            candidate, stage.getDisplayName(), requisition.getJobTitle())
                    : String.format("%s moved to %s for %s. Run the checks.",
                            candidate, stage.getDisplayName(), requisition.getJobTitle());
            tell(requisition.getTeamMemberIds(),
                    interview ? "Candidate needs an interview" : "Candidate needs checks",
                    message, "/applications/" + application.getId(), "Open candidate", NotificationType.TASK_ASSIGNED);
        } catch (Exception e) {
            logger.error("Could not notify the requisition team about application {}: {}",
                    application.getId(), e.getMessage(), e);
        }
    }

    private void tell(Collection<String> memberIds, String title, String message, String url, String label,
                       NotificationType type) {
        if (memberIds == null) {
            return;
        }
        List<User> recipients = memberIds.stream()
                .filter(Objects::nonNull)
                .distinct()
                .map(userRepository::findById)
                .flatMap(Optional::stream)
                .filter(user -> user.getRole() == User.Role.HR_ADMINISTRATOR && user.isEnabled())
                .toList();
        for (User recipient : recipients) {
            notificationService.sendInternalNotification(recipient.getId(), title, message,
                    type, NotificationPriority.HIGH, url, label);
        }
    }

    private static String candidateName(Application application) {
        Applicant applicant = application.getApplicant();
        if (applicant == null) {
            return "A candidate";
        }
        String first = applicant.getName() == null ? "" : applicant.getName().trim();
        String last = applicant.getSurname() == null ? "" : applicant.getSurname().trim();
        String full = (first + " " + last).trim();
        return full.isEmpty() ? "A candidate" : full;
    }
}
