package com.arthmatic.shumelahire.service;

import com.arthmatic.shumelahire.dto.AssignedInterviewResponse;
import com.arthmatic.shumelahire.dto.InterviewSummaryResponse;
import com.arthmatic.shumelahire.entity.*;
import com.arthmatic.shumelahire.repository.InterviewDataRepository;
import com.arthmatic.shumelahire.repository.InterviewFeedbackDataRepository;
import com.arthmatic.shumelahire.repository.ApplicationDataRepository;
import com.arthmatic.shumelahire.repository.ApplicantDataRepository;
import com.arthmatic.shumelahire.repository.JobPostingDataRepository;
import com.arthmatic.shumelahire.repository.RequisitionDataRepository;
import com.arthmatic.shumelahire.repository.UserDataRepository;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.LocalDateTime;
import java.time.DayOfWeek;
import java.util.*;
import java.util.stream.Collectors;

@Service
@Transactional
public class InterviewService {

    private static final Logger log = LoggerFactory.getLogger(InterviewService.class);

    /**
     * Optional so a deployment with no retention policy is not a wiring failure, and so services
     * constructed directly in unit tests do not need it. Guarded at every call site.
     */
    @Autowired(required = false)
    private TalentPoolRetentionService talentPoolRetentionService;


    @Autowired
    private InterviewDataRepository interviewRepository;

    @Autowired
    private ApplicationDataRepository applicationRepository;

    @Autowired
    private ApplicantDataRepository applicantRepository;

    @Autowired
    private JobPostingDataRepository jobPostingRepository;

    @Autowired
    private RequisitionDataRepository requisitionRepository;

    @Autowired
    private InterviewFeedbackDataRepository interviewFeedbackRepository;

    @Autowired
    private AuditLogService auditLogService;

    @Autowired
    private NotificationService notificationService;

    @Autowired
    private ApplicationLifecycleGuard applicationLifecycleGuard;

    @Autowired
    private OwnWork ownWork;

    @Autowired
    private InterviewPanelService interviewPanelService;

    @Autowired
    private UserDataRepository userRepository;

    /** Register #108-adjacent: the one number governing both halves of the automatic reminder —
     *  how overdue a write-up must be before its panel gets auto-chased, and how often a still-
     *  outstanding one gets chased again. Same "@Value with a hardcoded default" shape every other
     *  configurable reminder window in this codebase uses (ReferenceCheckService.reminderWindowDays,
     *  RequisitionKpiWarningService.warningDay) — there is no per-tenant settings store here to read
     *  from instead. */
    @Value("${shumelahire.interview.feedback-chase-after-days:3}")
    private int chaseAfterDays;

    private final ObjectMapper objectMapper = new ObjectMapper();

    // Core CRUD operations
    public Interview createInterview(Interview interview, String createdBy) {
        // Validate application exists and is in valid state
        Application application = applicationRepository.findById(interview.getApplication().getId())
                .orElseThrow(() -> new IllegalArgumentException("Application not found"));

        // Previously only excluded 4 terminal-ish statuses — an interview could still be scheduled
        // while the application was already sitting at Offer stage. Now scoped to the actual
        // window an interview makes sense in.
        applicationLifecycleGuard.requireStageWithin(application,
                PipelineStage.APPLICATION_RECEIVED, PipelineStage.FINAL_INTERVIEW, "schedule an interview");

        // The frontend sends only a flat applicationId; the controller resolves that into a bare
        // stub Application carrying nothing but that id (see InterviewController.createInterview).
        // Replacing it with the real, fully-fetched entity here means notifyInterviewScheduled
        // below — and the API response itself — see a real applicant/jobPosting instead of nulls.
        // Without this, notifyInterviewScheduled's app.getApplicant().getId() NullPointerExceptions
        // on every single interview creation: @Async is a no-op in this app (no @EnableAsync is
        // configured anywhere — see that finding separately), so the call runs synchronously and
        // an uncaught NPE here isn't an IllegalArgumentException/IllegalStateException, so it skips
        // the controller's catch block entirely and surfaces as a bare 500.
        interview.setApplication(application);

        // Set defaults
        interview.setCreatedBy(createdBy);
        interview.setCreatedAt(LocalDateTime.now());
        
        if (interview.getTitle() == null || interview.getTitle().trim().isEmpty()) {
            interview.setTitle(generateDefaultTitle(interview));
        }

        // Validate scheduling constraints
        validateInterviewScheduling(interview);

        Interview savedInterview = interviewRepository.save(interview);

        // Being interviewed is engagement by any reading. Recorded here rather than at
        // scheduleInterview because every path to a booked interview lands in this method.
        if (talentPoolRetentionService != null
                && savedInterview.getApplication() != null
                && savedInterview.getApplication().getApplicant() != null) {
            talentPoolRetentionService.recordEngagement(
                    savedInterview.getApplication().getApplicant().getId(), "interview scheduled");
        }
        
        auditLogService.logUserAction(
            createdBy,
            "INTERVIEW_CREATED",
            "Interview", savedInterview.getId(),
            String.format("Interview '%s' scheduled for %s",
                savedInterview.getTitle(),
                savedInterview.getScheduledAt())
        );

        // Every path to a booked interview lands here (see the engagement-recording comment
        // above) — reschedule/cancel/completion all notify the candidate, but nothing told them
        // about the original booking at all.
        notificationService.notifyInterviewScheduled(savedInterview);
        notificationService.notifyPanelOfBookingChange(savedInterview, expectedPanelistUserIds(savedInterview),
                "Interview booked", "you are on the panel", NotificationType.INTERVIEW_SCHEDULED);

        return savedInterview;
    }

    public Interview updateInterview(String id, Interview updatedInterview, String updatedBy) {
        Interview existingInterview = getInterviewById(id);
        
        // Store original values for audit
        String originalSchedule = existingInterview.getScheduledAt().toString();
        
        // Update fields
        existingInterview.setTitle(updatedInterview.getTitle());
        existingInterview.setType(updatedInterview.getType());
        existingInterview.setRound(updatedInterview.getRound());
        existingInterview.setScheduledAt(updatedInterview.getScheduledAt());
        existingInterview.setDurationMinutes(updatedInterview.getDurationMinutes());
        existingInterview.setLocation(updatedInterview.getLocation());
        existingInterview.setMeetingLink(updatedInterview.getMeetingLink());
        existingInterview.setPhoneNumber(updatedInterview.getPhoneNumber());
        existingInterview.setMeetingRoom(updatedInterview.getMeetingRoom());
        existingInterview.setInstructions(updatedInterview.getInstructions());
        existingInterview.setAgenda(updatedInterview.getAgenda());
        existingInterview.setInterviewerId(updatedInterview.getInterviewerId());
        existingInterview.setAdditionalInterviewers(updatedInterview.getAdditionalInterviewers());
        // Omitting this did not drop the attachment, as an older comment on the entity claimed:
        // the field is copied onto the already-loaded interview, which still carries its own guide,
        // so the value survived every edit — it simply could never be changed or removed again.
        // Copied unconditionally, unlike questionSetId below: InterviewScheduler always sends this
        // field, and sends null when the user clears the picker, so a null-guard would keep
        // detaching impossible.
        existingInterview.setInterviewGuideDocumentId(updatedInterview.getInterviewGuideDocumentId());
        if (updatedInterview.getQuestionSetId() != null) {
            existingInterview.setQuestionSetId(updatedInterview.getQuestionSetId());
        }
        existingInterview.setUpdatedAt(LocalDateTime.now());

        // Validate if schedule changed
        if (!originalSchedule.equals(updatedInterview.getScheduledAt().toString())) {
            validateInterviewScheduling(existingInterview);
        }

        Interview savedInterview = interviewRepository.save(existingInterview);
        
        auditLogService.logUserAction(
            updatedBy,
            "INTERVIEW_UPDATED",
            "Interview", savedInterview.getId(),
            String.format("Interview '%s' updated", savedInterview.getTitle())
        );

        return savedInterview;
    }

    public Interview getInterviewById(String id) {
        Interview interview = interviewRepository.findByIdWithDetails(id)
                .orElseThrow(() -> new IllegalArgumentException("Interview not found with id: " + id));
        hydrateInterviews(List.of(interview));
        return interview;
    }

    public void deleteInterview(String id, String deletedBy) {
        Interview interview = getInterviewById(id);
        
        if (!interview.canBeCancelled()) {
            throw new IllegalStateException("Interview cannot be deleted in current status: " + interview.getStatus());
        }
        
        auditLogService.logUserAction(
            deletedBy,
            "INTERVIEW_DELETED",
            "Interview", interview.getId(),
            String.format("Interview '%s' deleted", interview.getTitle())
        );
        
        interviewRepository.deleteById(id);
    }

    // Scheduling operations
    public Interview scheduleInterview(String applicationId, LocalDateTime scheduledAt,
                                     String interviewerId, InterviewType type,
                                     InterviewRound round, String scheduledBy) {
        Application application = applicationRepository.findById(applicationId)
                .orElseThrow(() -> new IllegalArgumentException("Application not found"));

        Interview interview = new Interview(application, scheduledAt, interviewerId, type);
        interview.setRound(round);
        
        return createInterview(interview, scheduledBy);
    }

    public Interview rescheduleInterview(String id, LocalDateTime newScheduledAt, 
                                       String reason, String rescheduledBy) {
        // Register #126: same rule as cancel and postpone. Rescheduling emails the candidate and
        // the whole panel quoting this reason (register #118), and the panel was sending the
        // literal 'Rescheduled' when its box was left blank. The reschedule-request accept path
        // composes its reason from the requester's own, so it satisfies this.
        requireReason("reschedule", reason);
        Interview interview = getInterviewById(id);
        
        if (!interview.canBeRescheduled()) {
            throw new IllegalStateException("Interview cannot be rescheduled in current status: " + interview.getStatus());
        }

        // Store original schedule
        LocalDateTime originalSchedule = interview.getScheduledAt();
        
        // Update schedule
        interview.setRescheduledFrom(originalSchedule);
        interview.setScheduledAt(newScheduledAt);
        interview.setRescheduleReason(reason);
        // Null-safe: the entity defaults this to 0, but toEntity copies the stored value over that
        // default, and rows written before the field existed have none. Every seeded interview is
        // in that state, so this threw an NPE — surfaced as a 500 — on any attempt to move one.
        int rescheduled = interview.getRescheduleCount() == null ? 0 : interview.getRescheduleCount();
        interview.setRescheduleCount(rescheduled + 1);
        interview.setStatus(InterviewStatus.RESCHEDULED);
        interview.setUpdatedAt(LocalDateTime.now());

        // Validate new schedule
        validateInterviewScheduling(interview);

        Interview savedInterview = interviewRepository.save(interview);
        
        auditLogService.logUserAction(
            rescheduledBy,
            "INTERVIEW_RESCHEDULED",
            "Interview", savedInterview.getId(),
            String.format("Interview rescheduled from %s to %s. Reason: %s",
                originalSchedule, newScheduledAt, reason)
        );

        notificationService.notifyInterviewRescheduled(savedInterview);
        notificationService.notifyPanelOfBookingChange(savedInterview, expectedPanelistUserIds(savedInterview),
                "Interview moved", "the time has changed", NotificationType.INTERVIEW_RESCHEDULED);

        return savedInterview;
    }

    /**
     * Refuses a booking change that does not say why.
     *
     * <p>Register #126. Cancelling and postponing both reach the candidate and the whole panel by
     * email, quoting the reason — so a blank or fabricated one is not an internal tidiness problem,
     * it is a statement made in IDC's name to the person whose interview was moved.
     */
    private static void requireReason(String action, String reason) {
        if (reason == null || reason.isBlank()) {
            throw new IllegalArgumentException("A reason is required to " + action + " an interview.");
        }
    }

    public Interview cancelInterview(String id, String reason, String cancelledBy) {
        // Register #126: `reason` is required by Spring but an empty string satisfies that, and the
        // panel defaulted a blank box to the literal 'Cancelled' — which is persisted and then sent
        // to the candidate and every panellist as the reason the interview was called off.
        requireReason("cancel", reason);
        Interview interview = getInterviewById(id);
        
        if (!interview.canBeCancelled()) {
            throw new IllegalStateException("Interview cannot be cancelled in current status: " + interview.getStatus());
        }

        interview.setStatus(InterviewStatus.CANCELLED);
        interview.setCancelledAt(LocalDateTime.now());
        interview.setCancellationReason(reason);
        interview.setUpdatedAt(LocalDateTime.now());

        Interview savedInterview = interviewRepository.save(interview);
        
        auditLogService.logUserAction(
            cancelledBy,
            "INTERVIEW_CANCELLED",
            "Interview", savedInterview.getId(),
            String.format("Interview cancelled. Reason: %s", reason)
        );

        notificationService.notifyInterviewCancelled(savedInterview);
        notificationService.notifyPanelOfBookingChange(savedInterview, expectedPanelistUserIds(savedInterview),
                "Interview cancelled", "it has been cancelled, do not attend",
                NotificationType.INTERVIEW_CANCELLED);

        return savedInterview;
    }

    public Interview postponeInterview(String id, String reason, String postponedBy) {
        requireReason("postpone", reason);
        Interview interview = getInterviewById(id);

        if (!interview.getStatus().canBePostponed()) {
            throw new IllegalStateException("Interview cannot be postponed in current status: " + interview.getStatus());
        }

        interview.setStatus(InterviewStatus.POSTPONED);
        // Register #126: the reason is required by the endpoint, and until now reached only the
        // audit log and the notification email. Neither is the record — a coordinator opening the
        // interview afterwards saw a postponement with no stated reason at all.
        interview.setPostponementReason(reason);
        interview.setUpdatedAt(LocalDateTime.now());

        Interview savedInterview = interviewRepository.save(interview);

        auditLogService.logUserAction(
            postponedBy,
            "INTERVIEW_POSTPONED",
            "Interview", savedInterview.getId(),
            String.format("Interview postponed. Reason: %s", reason)
        );

        // Postponing told nobody — not the candidate, not the panel. Both now hear about it.
        notificationService.notifyInterviewPostponed(savedInterview, reason);
        notificationService.notifyPanelOfBookingChange(savedInterview, expectedPanelistUserIds(savedInterview),
                "Interview postponed", "it has been postponed, a new date will follow",
                NotificationType.INTERVIEW_POSTPONED);

        return savedInterview;
    }

    /**
     * Record that the candidate did not attend.
     *
     * <p>Register #131. This resolves a stall that previously had no exit: past {@code endTime + 30}
     * minutes an interview can no longer be started, and {@code canBeRescheduled()} needs the slot
     * two hours in the future, so the only ways out of a passed slot were cancel and postpone. Since
     * register #126 cancelling requires a reason and emails the candidate and every panellist to say
     * the interview "has been cancelled" — false, and faintly absurd, for somebody who simply did not
     * turn up. The alternative was leaving it in the interviews page's "Slot passed" figure forever.
     *
     * <p><b>No reason parameter, by design.</b> Arthur's call on 27 Dec, and the right one: this
     * records an observation of fact, so there is nothing to explain. Ending the candidacy because of
     * it is a separate decision, taken separately, and that one is a rejection — which has required a
     * reason since #126. Marking a no-show deliberately leaves the application exactly where it is.
     */
    public Interview markNoShow(String id, String markedBy) {
        Interview interview = getInterviewById(id);

        if (!interview.canBeMarkedNoShow()) {
            throw new IllegalStateException(
                "Interview cannot be recorded as a no-show in its current status or before its "
                + "scheduled start: " + interview.getStatus());
        }

        interview.setStatus(InterviewStatus.NO_SHOW);
        interview.setNoShowRecordedAt(LocalDateTime.now());
        interview.setUpdatedAt(LocalDateTime.now());

        Interview savedInterview = interviewRepository.save(interview);

        auditLogService.logUserAction(
            markedBy,
            "INTERVIEW_NO_SHOW",
            "Interview", savedInterview.getId(),
            "Candidate did not attend"
        );

        notificationService.notifyInterviewNoShow(savedInterview, markedBy);

        return savedInterview;
    }

    public Interview startInterview(String id, String startedBy) {
        Interview interview = getInterviewById(id);
        
        if (!interview.canBeStarted()) {
            throw new IllegalStateException("Interview cannot be started at this time");
        }

        interview.setStatus(InterviewStatus.IN_PROGRESS);
        interview.setStartedAt(LocalDateTime.now());
        interview.setUpdatedAt(LocalDateTime.now());

        Interview savedInterview = interviewRepository.save(interview);
        
        auditLogService.logUserAction(
            startedBy,
            "INTERVIEW_STARTED",
            "Interview", savedInterview.getId(),
            "Interview started"
        );

        return savedInterview;
    }

    public Interview completeInterview(String id, String completedBy) {
        Interview interview = getInterviewById(id);
        
        if (!interview.canBeCompleted()) {
            throw new IllegalStateException("Interview cannot be completed in current status: " + interview.getStatus());
        }

        interview.setStatus(InterviewStatus.COMPLETED);
        interview.setCompletedAt(LocalDateTime.now());
        interview.setUpdatedAt(LocalDateTime.now());

        Interview savedInterview = interviewRepository.save(interview);
        
        auditLogService.logUserAction(
            completedBy,
            "INTERVIEW_COMPLETED",
            "Interview", savedInterview.getId(),
            "Interview completed"
        );

        notificationService.notifyInterviewCompleted(savedInterview);

        return savedInterview;
    }

    // Feedback operations
    public InterviewFeedback submitFeedback(String interviewId, String feedback, Integer rating,
                                           Integer communicationSkills, Integer technicalSkills,
                                           Integer culturalFit, String overallImpression,
                                           InterviewRecommendation recommendation, String nextSteps,
                                           String technicalAssessment, String candidateQuestions,
                                           String interviewerNotes, String submittedBy,
                                           String interviewerName, String declarationNote) {
        Interview interview = getInterviewById(interviewId);

        if (interview.getStatus() != InterviewStatus.COMPLETED) {
            throw new IllegalStateException("Feedback can only be submitted for completed interviews");
        }

        // Check if this user already submitted feedback — update if so
        InterviewFeedback feedbackEntity = interviewFeedbackRepository
            .findByInterviewIdAndSubmittedBy(interviewId, String.valueOf(submittedBy))
            .orElse(new InterviewFeedback());

        boolean isUpdate = feedbackEntity.getId() != null;

        feedbackEntity.setInterview(interview);
        feedbackEntity.setSubmittedBy(submittedBy);
        feedbackEntity.setInterviewerName(interviewerName);
        feedbackEntity.setFeedback(feedback);
        feedbackEntity.setRating(rating);
        feedbackEntity.setCommunicationSkills(communicationSkills);
        feedbackEntity.setTechnicalSkills(technicalSkills);
        feedbackEntity.setCulturalFit(culturalFit);
        feedbackEntity.setOverallImpression(overallImpression);
        feedbackEntity.setRecommendation(recommendation);
        feedbackEntity.setNextSteps(nextSteps);
        feedbackEntity.setTechnicalAssessment(technicalAssessment);
        feedbackEntity.setCandidateQuestions(candidateQuestions);
        feedbackEntity.setInterviewerNotes(interviewerNotes);
        feedbackEntity.setDeclarationNote(declarationNote);

        InterviewFeedback saved = interviewFeedbackRepository.save(feedbackEntity);

        // Also update the legacy feedback field on Interview for backwards compatibility
        interview.setFeedback(feedback);
        interview.setRating(rating);
        interview.setRecommendation(recommendation);
        interview.setFeedbackSubmittedAt(LocalDateTime.now());
        interview.setUpdatedAt(LocalDateTime.now());
        interviewRepository.save(interview);

        auditLogService.logUserAction(
            submittedBy,
            isUpdate ? "INTERVIEW_FEEDBACK_UPDATED" : "INTERVIEW_FEEDBACK_SUBMITTED",
            "InterviewFeedback", feedbackEntity.getId(),
            String.format("Interview feedback %s with recommendation: %s",
                isUpdate ? "updated" : "submitted", recommendation.getDisplayName())
        );

        return saved;
    }

    public List<InterviewFeedback> getFeedbacksForInterview(String interviewId) {
        return interviewFeedbackRepository.findByInterviewIdOrderBySubmittedAtDesc(interviewId);
    }

    public Optional<InterviewFeedback> getFeedbackByInterviewAndUser(String interviewId, String userId) {
        return interviewFeedbackRepository.findByInterviewIdAndSubmittedBy(interviewId, userId);
    }

    public void deleteFeedback(String feedbackId, String deletedBy) {
        InterviewFeedback feedback = interviewFeedbackRepository.findById(feedbackId)
            .orElseThrow(() -> new IllegalArgumentException("Feedback not found: " + feedbackId));

        if (!feedback.getSubmittedBy().equals(deletedBy)) {
            throw new IllegalStateException("Only the feedback author can delete their feedback");
        }

        interviewFeedbackRepository.deleteById(feedback.getId());

        auditLogService.logUserAction(
            deletedBy,
            "INTERVIEW_FEEDBACK_DELETED",
            // Read before the row goes; the in-memory entity still carries it.
            "InterviewFeedback", feedback.getId(),
            String.format("Deleted feedback %d for interview %d", feedbackId, feedback.getInterview().getId())
        );
    }

    // Search and retrieval
    /** When {@code ownerId} is given, only that person's own work (see {@link OwnWork}). */
    public Page<Interview> searchInterviews(String searchTerm, InterviewStatus status,
                                          InterviewType type, InterviewRound round,
                                          String interviewerId, LocalDateTime startDate,
                                          LocalDateTime endDate, Pageable pageable, String ownerId) {
        Page<Interview> page = interviewRepository.searchInterviews(searchTerm, status, type, round,
                interviewerId, startDate, endDate, ownerId == null ? pageable : OwnWork.EVERYTHING);
        if (ownerId != null) {
            page = OwnWork.page(page.getContent(), ownWork.interviewsOf(ownerId), pageable);
        }
        hydrateInterviews(page.getContent());
        return page;
    }

    public List<Interview> getInterviewsByApplication(String applicationId) {
        List<Interview> interviews = interviewRepository.findByApplicationIdOrderByScheduledAtDesc(applicationId);
        hydrateInterviews(interviews);
        return interviews;
    }

    public List<Interview> getInterviewerSchedule(String interviewerId, LocalDateTime startDate, LocalDateTime endDate) {
        List<Interview> interviews = interviewRepository.findInterviewerSchedule(interviewerId, startDate, endDate);
        hydrateInterviews(interviews);
        return interviews;
    }

    public List<Interview> getUpcomingInterviews(int days) {
        LocalDateTime now = LocalDateTime.now();
        LocalDateTime futureTime = now.plusDays(days);
        List<Interview> interviews = interviewRepository.findUpcomingInterviews(now, futureTime);
        hydrateInterviews(interviews);
        return interviews;
    }

    /**
     * Upcoming interviews for candidates under a job posting linked to a requisition this Hiring
     * Manager is assigned to — additive alongside {@link #getUpcomingInterviews}, which stays
     * tenant-wide for every role. Deliberately not {@link #getInterviewerSchedule}, which answers
     * a different question ("interviews I personally conduct") — a Hiring Manager's interest here
     * is interviews happening on their candidates, not ones they're interviewing.
     *
     * <p>Same windowing as {@code findUpcomingInterviews}'s own filter (SCHEDULED, strictly
     * between now and the horizon), replicated in memory since there is no batch
     * "upcoming interviews for these application ids" repository query.
     */
    public List<Interview> getMyUpcomingInterviews(String hiringManagerId, int days) {
        List<String> requisitionIds = requisitionRepository.findByHiringManagerId(hiringManagerId).stream()
                .map(Requisition::getId)
                .toList();
        if (requisitionIds.isEmpty()) return List.of();

        List<String> jobPostingIds = jobPostingRepository.findByRequisitionIdIn(requisitionIds).stream()
                .map(JobPosting::getId)
                .toList();
        if (jobPostingIds.isEmpty()) return List.of();

        List<String> applicationIds = jobPostingIds.stream()
                .flatMap(id -> applicationRepository.findByJobPostingIdOrderBySubmittedAtDesc(id).stream())
                .map(Application::getId)
                .toList();
        if (applicationIds.isEmpty()) return List.of();

        LocalDateTime now = LocalDateTime.now();
        LocalDateTime futureTime = now.plusDays(days);
        List<Interview> interviews = applicationIds.stream()
                .flatMap(id -> interviewRepository.findByApplicationId(id).stream())
                .filter(i -> i.getStatus() == InterviewStatus.SCHEDULED
                        && i.getScheduledAt() != null
                        && i.getScheduledAt().isAfter(now)
                        && i.getScheduledAt().isBefore(futureTime))
                .collect(Collectors.toList());
        hydrateInterviews(interviews);
        return interviews;
    }

    public List<Interview> getOverdueInterviews() {
        List<Interview> interviews = interviewRepository.findOverdueInterviews(LocalDateTime.now());
        hydrateInterviews(interviews);
        return interviews;
    }

    // Availability and conflict checking (uses JPQL + Java filtering for DB portability)
    public boolean isInterviewerAvailable(String interviewerId, LocalDateTime startTime, int durationMinutes) {
        // A null interviewerId means no interviewer is assigned yet, not a
        // real GSI query — querying the repository with null risks the
        // DynamoDB SDK itself rejecting the key, which would otherwise
        // surface as yet another confusing 404 via the same catch-all this
        // method's caller (validateInterviewScheduling) feeds into.
        if (interviewerId == null) {
            return true;
        }
        LocalDateTime endTime = startTime.plusMinutes(durationMinutes);
        List<Interview> potentialConflicts = interviewRepository.findPotentialInterviewerConflicts(interviewerId, endTime);
        return potentialConflicts.stream()
                .noneMatch(i -> i.hasConflictWith(startTime, endTime));
    }

    public boolean isMeetingRoomAvailable(String meetingRoom, LocalDateTime startTime, int durationMinutes) {
        LocalDateTime endTime = startTime.plusMinutes(durationMinutes);
        List<Interview> potentialConflicts = interviewRepository.findPotentialMeetingRoomConflicts(meetingRoom, endTime);
        return potentialConflicts.stream()
                .noneMatch(i -> i.hasConflictWith(startTime, endTime));
    }

    public List<LocalDateTime> getSuggestedTimeSlots(String interviewerId, LocalDateTime preferredDate, 
                                                   int durationMinutes, int numberOfSuggestions) {
        List<LocalDateTime> suggestions = new ArrayList<>();
        LocalDateTime currentSlot = getNextBusinessHour(preferredDate);
        
        int suggestionCount = 0;
        int maxAttempts = 100; // Prevent infinite loop
        int attempts = 0;
        
        while (suggestionCount < numberOfSuggestions && attempts < maxAttempts) {
            if (isBusinessHour(currentSlot) && 
                isInterviewerAvailable(interviewerId, currentSlot, durationMinutes)) {
                suggestions.add(currentSlot);
                suggestionCount++;
            }
            
            currentSlot = currentSlot.plusMinutes(30); // 30-minute intervals
            attempts++;
        }
        
        return suggestions;
    }

    // Analytics and reporting
    public Map<String, Object> getInterviewAnalytics(LocalDateTime startDate, LocalDateTime endDate) {
        Map<String, Object> analytics = new HashMap<>();
        
        // Status statistics
        List<Object[]> statusStats = interviewRepository.getInterviewStatusStatistics(startDate, endDate);
        Map<String, Long> statusCounts = statusStats.stream()
                .collect(Collectors.toMap(
                    row -> row[0].toString(),
                    row -> (Long) row[1]
                ));
        analytics.put("statusStatistics", statusCounts);
        
        // Round statistics
        List<Object[]> roundStats = interviewRepository.getInterviewRoundStatistics(startDate, endDate);
        Map<String, Long> roundCounts = roundStats.stream()
                .collect(Collectors.toMap(
                    row -> row[0].toString(),
                    row -> (Long) row[1]
                ));
        analytics.put("roundStatistics", roundCounts);
        
        // Average rating
        Optional<Double> avgRating = interviewRepository.getAverageInterviewRating(startDate, endDate);
        analytics.put("averageRating", avgRating.orElse(0.0));
        
        // Other metrics
        analytics.put("totalInterviews", interviewRepository.count());
        analytics.put("upcomingInterviews", getUpcomingInterviews(7).size());
        analytics.put("overdueInterviews", getOverdueInterviews().size());
        analytics.put("awaitingFeedback", interviewRepository.findInterviewsRequiringFeedback().size());
        
        return analytics;
    }

    // ── Application/Applicant hydration ──────────────────────────────────────

    /**
     * Populates the Application and nested Applicant on each Interview.
     * DynamoDB stores these as foreign keys; this resolves them to full objects
     * so JSON serialisation includes candidate name, email, and job title.
     */
    private void hydrateInterviews(List<Interview> interviews) {
        if (interviews == null || interviews.isEmpty()) return;

        // Who actually wrote this interview up, and who was expected to — feeds
        // Interview.requiresFeedback()/getFeedbackCount(), both otherwise reading an in-memory
        // list nothing else ever populates. Independent of the application/applicant/job-posting
        // hydration below, so it runs even for a batch with no resolvable application.
        for (Interview interview : interviews) {
            if (interview.getId() == null) continue;
            interview.setFeedbacks(interviewFeedbackRepository.findByInterviewIdOrderBySubmittedAtDesc(interview.getId()));
            interview.setExpectedPanelistUserIds(new ArrayList<>(expectedPanelistUserIds(interview)));
        }

        // Collect unique applicationIds
        Set<String> appIds = interviews.stream()
                .map(Interview::getApplicationId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        if (appIds.isEmpty()) return;

        // Batch-fetch applications
        Map<String, Application> appMap = new HashMap<>();
        for (String appId : appIds) {
            applicationRepository.findById(appId).ifPresent(app -> appMap.put(app.getId(), app));
        }

        // Collect unique applicantIds from fetched applications
        Set<String> applicantIds = appMap.values().stream()
                .filter(app -> app.getApplicant() != null && app.getApplicant().getId() != null)
                .map(app -> app.getApplicant().getId())
                .collect(Collectors.toSet());

        // Batch-fetch applicants
        Map<String, Applicant> applicantMap = new HashMap<>();
        for (String applicantId : applicantIds) {
            applicantRepository.findById(applicantId).ifPresent(a -> applicantMap.put(a.getId(), a));
        }

        // Batch-fetch job postings
        Set<String> jobPostingIds = appMap.values().stream()
                .filter(app -> app.getJobPostingId() != null)
                .map(Application::getJobPostingId)
                .collect(Collectors.toSet());

        Map<String, JobPosting> jobPostingMap = new HashMap<>();
        for (String jpId : jobPostingIds) {
            jobPostingRepository.findById(jpId).ifPresent(jp -> jobPostingMap.put(jp.getId(), jp));
        }

        // Wire applicants and job postings into applications, applications into interviews
        for (Application app : appMap.values()) {
            if (app.getApplicant() != null && app.getApplicant().getId() != null) {
                Applicant fullApplicant = applicantMap.get(app.getApplicant().getId());
                if (fullApplicant != null) {
                    app.setApplicant(fullApplicant);
                }
            }
            if (app.getJobPostingId() != null) {
                JobPosting fullJobPosting = jobPostingMap.get(app.getJobPostingId());
                if (fullJobPosting != null) {
                    app.setJobPosting(fullJobPosting);
                }
            }
        }
        for (Interview interview : interviews) {
            String appId = interview.getApplicationId();
            if (appId != null && appMap.containsKey(appId)) {
                interview.setApplication(appMap.get(appId));
            }
        }
    }

    // Utility methods
    private void validateInterviewScheduling(Interview interview) {
        // Check if interviewer is available
        if (!isInterviewerAvailable(interview.getInterviewerId(), 
                                   interview.getScheduledAt(), 
                                   interview.getDurationMinutes())) {
            throw new IllegalStateException("Interviewer is not available at the scheduled time");
        }
        
        // Check meeting room availability if specified
        if (interview.getMeetingRoom() != null && !interview.getMeetingRoom().trim().isEmpty()) {
            if (!isMeetingRoomAvailable(interview.getMeetingRoom(), 
                                      interview.getScheduledAt(), 
                                      interview.getDurationMinutes())) {
                throw new IllegalStateException("Meeting room is not available at the scheduled time");
            }
        }
        
        // Validate business hours
        //
        // IllegalStateException, not IllegalArgumentException, to match the
        // interviewer/room-conflict checks above: updateInterview's caller
        // (InterviewController.updateInterview) maps IllegalArgumentException
        // to 404 Not Found — appropriate for getInterviewById's "no such
        // interview" case a few lines up this call stack, but not for "this
        // update is invalid". Using the same exception type here meant a
        // perfectly legitimate update that merely failed this scheduling
        // rule (e.g. a client-side timezone bug producing a time outside the
        // window) came back as a plain "not found", indistinguishable from
        // the interview genuinely not existing.
        if (!isBusinessHour(interview.getScheduledAt())) {
            throw new IllegalStateException("Interview must be scheduled during business hours");
        }

        // Validate minimum advance notice (2 hours)
        if (interview.getScheduledAt().isBefore(LocalDateTime.now().plusHours(2))) {
            throw new IllegalStateException("Interview must be scheduled at least 2 hours in advance");
        }
    }


    private String generateDefaultTitle(Interview interview) {
        if (interview.getApplication() != null && 
            interview.getApplication().getJobPosting() != null) {
            return interview.getRound().getDisplayName() + " - " + 
                   interview.getApplication().getJobPosting().getTitle();
        }
        return interview.getRound().getDisplayName() + " Interview";
    }

    private boolean isBusinessHour(LocalDateTime dateTime) {
        DayOfWeek dayOfWeek = dateTime.getDayOfWeek();
        int hour = dateTime.getHour();
        
        // Monday to Friday, 8 AM to 6 PM
        return dayOfWeek != DayOfWeek.SATURDAY && 
               dayOfWeek != DayOfWeek.SUNDAY && 
               hour >= 8 && hour < 18;
    }

    private LocalDateTime getNextBusinessHour(LocalDateTime dateTime) {
        LocalDateTime next = dateTime;
        
        while (!isBusinessHour(next)) {
            if (next.getHour() < 8) {
                next = next.withHour(8).withMinute(0).withSecond(0);
            } else if (next.getHour() >= 18) {
                next = next.plusDays(1).withHour(8).withMinute(0).withSecond(0);
            } else if (next.getDayOfWeek() == DayOfWeek.SATURDAY) {
                next = next.plusDays(2).withHour(8).withMinute(0).withSecond(0);
            } else if (next.getDayOfWeek() == DayOfWeek.SUNDAY) {
                next = next.plusDays(1).withHour(8).withMinute(0).withSecond(0);
            }
        }
        
        return next;
    }

    // Additional interviewer management
    public List<Long> getAdditionalInterviewers(Interview interview) {
        if (interview.getAdditionalInterviewers() == null || 
            interview.getAdditionalInterviewers().trim().isEmpty()) {
            return new ArrayList<>();
        }
        
        try {
            return objectMapper.readValue(interview.getAdditionalInterviewers(), 
                                        objectMapper.getTypeFactory().constructCollectionType(List.class, Long.class));
        } catch (JsonProcessingException e) {
            return new ArrayList<>();
        }
    }

    public void setAdditionalInterviewers(Interview interview, List<Long> interviewerIds) {
        try {
            interview.setAdditionalInterviewers(objectMapper.writeValueAsString(interviewerIds));
        } catch (JsonProcessingException e) {
            interview.setAdditionalInterviewers("[]");
        }
    }

    // Reminder and notification methods
    public List<Interview> getInterviewsNeedingReminders(int hoursAhead) {
        LocalDateTime now = LocalDateTime.now();
        LocalDateTime reminderTime = now.plusHours(hoursAhead);
        return interviewRepository.findInterviewsNeedingReminders(now, reminderTime);
    }

    /**
     * Record that a reminder went out. Sets both {@code reminderSent} and {@code reminderSentAt};
     * {@code findInterviewsNeedingReminders} excludes an interview once {@code reminderSentAt} is
     * set, so a reminded interview does not reappear on the next sweep.
     */
    public void markReminderSent(String interviewId) {
        Interview interview = getInterviewById(interviewId);
        interview.setReminderSent(true);
        interview.setReminderSentAt(LocalDateTime.now());
        interviewRepository.save(interview);
    }

    /**
     * Counts describing the whole interview set.
     *
     * <p>Reads every interview once and derives the figures from that single pass. The alternative
     * — one query per figure against {@code /upcoming}, {@code /overdue} and
     * {@code /pending-feedback} — costs three round trips to answer one question, and the three
     * would not be consistent with each other.
     */
    @Transactional(readOnly = true)
    /**
     * The interviews this person conducts, soonest first, as lead or on the panel.
     *
     * <p>Panel members are stored as names ({@code additionalInterviewers}, comma-separated), so the
     * panel is matched on the exact name the interviewer picker offered; the lead is matched on id.
     */
    public List<AssignedInterviewResponse> getAssignedInterviews(String userId, String fullName) {
        List<Interview> mine = interviewRepository.findAll().stream()
                .filter(i -> userId.equals(i.getInterviewerId()) || isOnPanel(i, fullName))
                .sorted(Comparator.comparing(Interview::getScheduledAt,
                        Comparator.nullsLast(Comparator.naturalOrder())))
                .collect(Collectors.toList());
        hydrateInterviews(mine);
        return mine.stream()
                .map(i -> AssignedInterviewResponse.from(i,
                        userId.equals(i.getInterviewerId()),
                        i.getStatus() == InterviewStatus.COMPLETED && interviewFeedbackRepository
                                .findByInterviewIdAndSubmittedBy(i.getId(), userId).isPresent()))
                .toList();
    }

    private static boolean isOnPanel(Interview interview, String fullName) {
        String panel = interview.getAdditionalInterviewers();
        if (panel == null || fullName == null || fullName.isBlank()) return false;
        return Arrays.stream(panel.split(",")).anyMatch(name -> name.trim().equalsIgnoreCase(fullName.trim()));
    }

    public InterviewSummaryResponse summary() {
        return summary(null);
    }

    /** The same counts, over one person's own work when {@code ownerId} is given. */
    public InterviewSummaryResponse summary(String ownerId) {
        List<Interview> interviews = interviewRepository.findAll();
        if (ownerId != null) {
            interviews = interviews.stream().filter(ownWork.interviewsOf(ownerId)).toList();
        }
        // Real feedback/panel data, not the in-memory fields nothing else populates — see
        // Interview.requiresFeedback().
        hydrateInterviews(interviews);
        return InterviewSummaryResponse.from(interviews, LocalDateTime.now());
    }

    public List<Interview> getInterviewsRequiringFeedback() {
        return interviewRepository.findInterviewsRequiringFeedback();
    }

    /** The primary interviewer plus the real panel roster (register #90) — everyone expected to
     *  independently write this interview up. */
    private Set<String> expectedPanelistUserIds(Interview interview) {
        Set<String> ids = new LinkedHashSet<>();
        if (interview.getInterviewerId() != null) {
            ids.add(interview.getInterviewerId());
        }
        interviewPanelService.getPanelForInterview(interview.getId())
            .forEach(member -> ids.add(member.getUserId()));
        return ids;
    }

    public void requestFeedback(String interviewId) {
        Interview interview = getInterviewById(interviewId);

        // Chasing is for whoever hasn't written theirs up yet — not the whole expected panel
        // regardless, and not Interview.requiresFeedback()'s old "has anyone submitted at all"
        // reading, which marked the interview done the moment any one panelist responded.
        Set<String> outstanding = new LinkedHashSet<>(expectedPanelistUserIds(interview));
        Set<String> alreadySubmitted = interviewFeedbackRepository.findByInterviewIdOrderBySubmittedAtDesc(interviewId)
            .stream()
            .map(InterviewFeedback::getSubmittedBy)
            .collect(Collectors.toSet());
        outstanding.removeAll(alreadySubmitted);

        // Nobody left to chase — leave feedbackRequestedAt untouched rather than stamping "we just
        // asked" when no notification actually went out.
        if (outstanding.isEmpty()) {
            return;
        }

        interview.setFeedbackRequestedAt(LocalDateTime.now());
        interviewRepository.save(interview);

        notificationService.notifyInterviewFeedbackRequested(interview, outstanding);
    }

    /**
     * The automatic version of the "Chase write-ups" button (register #106/#511) — until now,
     * {@link #requestFeedback} only ever ran when a recruiter opened the confirm dialog and
     * clicked it. Scans every interview once per sweep rather than a cheap pre-filtered query:
     * {@code InterviewDataRepository.findInterviewsRequiringFeedback()} filters on the legacy
     * single {@code feedback} field — the exact "done the moment any one panelist responds" bug
     * {@link #requestFeedback}'s own comment already fixed for the manual path — so it cannot be
     * reused here without reintroducing it. {@link InterviewSummaryResponse#finishedAt} is the one
     * definition of "how overdue", shared with the summary banner on {@code /interviews} rather
     * than grown a second time here.
     *
     * <p>Recurring, not a one-time notice (contrast {@code RequisitionKpiWarningService}'s single
     * warning, and the referee half of {@code ReferenceCheckService.sendOverdueReminders()}) — a
     * panelist is staff who can reasonably be nudged again every {@code chaseAfterDays}, not a
     * third party outside the organisation. Every interview still overdue, freshly chased this
     * sweep or not, goes into one digest notification to every HR_MANAGER/ADMIN — the escalation
     * audience for "recruiters aren't getting these written up", which stays silent otherwise;
     * nothing surfaced this to anyone before (see the audit that preceded this build).
     */
    public void sendOverdueFeedbackReminders() {
        LocalDateTime now = LocalDateTime.now();
        List<Interview> interviews = interviewRepository.findAll();
        hydrateInterviews(interviews);

        List<Interview> overdue = new ArrayList<>();
        int chased = 0;
        for (Interview interview : interviews) {
            if (!interview.requiresFeedback()) {
                continue;
            }
            LocalDateTime finishedAt = InterviewSummaryResponse.finishedAt(interview);
            if (finishedAt == null || Duration.between(finishedAt, now).toDays() < chaseAfterDays) {
                continue;
            }
            overdue.add(interview);

            LocalDateTime lastChased = interview.getFeedbackRequestedAt();
            boolean dueForAChase = lastChased == null
                    || Duration.between(lastChased, now).toDays() >= chaseAfterDays;
            if (dueForAChase) {
                requestFeedback(interview.getId());
                chased++;
            }
        }

        if (!overdue.isEmpty()) {
            notifyHrAndAdminOfOverdueFeedback(overdue, now);
        }

        log.info("Interview feedback reminder sweep: {} interview(s) overdue by at least {} day(s), "
                + "{} chased this run", overdue.size(), chaseAfterDays, chased);
    }

    private void notifyHrAndAdminOfOverdueFeedback(List<Interview> overdue, LocalDateTime now) {
        long oldestDays = overdue.stream()
                .map(InterviewSummaryResponse::finishedAt)
                .filter(Objects::nonNull)
                .mapToLong(finishedAt -> Duration.between(finishedAt, now).toDays())
                .max()
                .orElse(chaseAfterDays);

        String message = String.format(
                "%d interview%s %s waiting %d+ days for a write-up. The oldest has been outstanding %d day%s.",
                overdue.size(), overdue.size() == 1 ? "" : "s", overdue.size() == 1 ? "is" : "are",
                chaseAfterDays, oldestDays, oldestDays == 1 ? "" : "s");

        Set<String> recipientIds = new LinkedHashSet<>();
        userRepository.findByRole(User.Role.HR_MANAGER).forEach(u -> recipientIds.add(u.getId()));
        userRepository.findByRole(User.Role.ADMIN).forEach(u -> recipientIds.add(u.getId()));

        for (String recipientId : recipientIds) {
            notificationService.sendInternalNotification(recipientId, "Interview write-ups overdue",
                    message, NotificationType.INTERVIEW_FEEDBACK_OVERDUE, NotificationPriority.HIGH);
        }

        auditLogService.saveLog("SYSTEM", "INTERVIEW_FEEDBACK_OVERDUE_DIGEST", "INTERVIEW", message);
    }
}