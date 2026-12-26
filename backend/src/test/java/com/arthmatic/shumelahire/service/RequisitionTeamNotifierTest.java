package com.arthmatic.shumelahire.service;

import com.arthmatic.shumelahire.entity.*;
import com.arthmatic.shumelahire.entity.Requisition.RequisitionStatus;
import com.arthmatic.shumelahire.repository.RequisitionDataRepository;
import com.arthmatic.shumelahire.repository.UserDataRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

/** Only HR Administrators on the team are told, and only about the three agreed events. */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class RequisitionTeamNotifierTest {

    @Mock private RequisitionDataRepository requisitionRepository;
    @Mock private UserDataRepository userRepository;
    @Mock private ApplicationJobPostingResolver resolver;
    @Mock private NotificationService notifications;

    private RequisitionTeamNotifier notifier;
    private Requisition requisition;
    private Application application;

    @BeforeEach
    void setUp() {
        notifier = new RequisitionTeamNotifier(requisitionRepository, userRepository, resolver, notifications);
        user("hr-admin", User.Role.HR_ADMINISTRATOR);
        user("recruiter", User.Role.RECRUITER);
        user("disabled", User.Role.HR_ADMINISTRATOR).setEnabled(false);

        requisition = new Requisition();
        requisition.setId("req-1");
        requisition.setJobTitle("Dealmaker");
        requisition.setStatus(RequisitionStatus.APPROVED);
        requisition.setTeamMemberIds(List.of("recruiter", "hr-admin", "disabled", "ghost"));
        when(requisitionRepository.findById("req-1")).thenReturn(Optional.of(requisition));

        JobPosting posting = new JobPosting();
        posting.setRequisitionId("req-1");
        when(resolver.resolve(any())).thenReturn(Optional.of(posting));

        Applicant applicant = new Applicant();
        applicant.setName("Naledi");
        applicant.setSurname("Botha");
        application = new Application();
        application.setId("app-1");
        application.setApplicant(applicant);
    }

    private User user(String id, User.Role role) {
        User u = new User();
        u.setId(id);
        u.setRole(role);
        when(userRepository.findById(id)).thenReturn(Optional.of(u));
        return u;
    }

    private void verifyToldOnce(String title, String url) {
        verify(notifications).sendInternalNotification(eq("hr-admin"), contains(title), contains("Dealmaker"),
                eq(NotificationType.TASK_ASSIGNED), any(), eq(url), any());
        verifyNoMoreInteractions(notifications);
    }

    @Test
    @DisplayName("Approval reaches the HR Administrator and nobody else on the team")
    void approved() {
        notifier.requisitionApproved(requisition);
        verifyToldOnce("Requisition approved", "/requisitions/req-1");
    }

    @Test
    @DisplayName("Added after approval: told at once. Added before: told on approval")
    void added() {
        requisition.setStatus(RequisitionStatus.PENDING_HR_APPROVAL);
        notifier.membersAdded(requisition, List.of("hr-admin"));
        verifyNoInteractions(notifications);

        requisition.setStatus(RequisitionStatus.APPROVED);
        notifier.membersAdded(requisition, List.of("hr-admin"));
        verifyToldOnce("Requisition approved", "/requisitions/req-1");
    }

    @ParameterizedTest
    @EnumSource(PipelineStage.class)
    @DisplayName("Interview rounds and check stages notify; every other stage is silent")
    void stages(PipelineStage to) {
        notifier.candidateMoved(application, null, to);
        switch (to) {
            case FIRST_INTERVIEW, SECOND_INTERVIEW, PANEL_INTERVIEW, MANAGER_INTERVIEW, FINAL_INTERVIEW ->
                    verifyToldOnce("needs an interview", "/applications/app-1");
            case REFERENCE_CHECK, BACKGROUND_CHECK -> verifyToldOnce("needs checks", "/applications/app-1");
            default -> verifyNoInteractions(notifications);
        }
    }

    @Test
    @DisplayName("A status change that stands for a stage move notifies once")
    void statusChange() {
        notifier.candidateStatusChanged(application, PipelineStage.INITIAL_SCREENING, ApplicationStatus.INTERVIEW_SCHEDULED);
        verifyToldOnce("needs an interview", "/applications/app-1");
    }

    @Test
    @DisplayName("A completed interview, or a status the stage already fits, sends nothing")
    void silentStatusChanges() {
        notifier.candidateStatusChanged(application, PipelineStage.INITIAL_SCREENING, ApplicationStatus.INTERVIEW_COMPLETED);
        notifier.candidateStatusChanged(application, PipelineStage.PANEL_INTERVIEW, ApplicationStatus.INTERVIEW_SCHEDULED);
        notifier.candidateStatusChanged(application, PipelineStage.BACKGROUND_CHECK, ApplicationStatus.REFERENCE_CHECK);
        verifyNoInteractions(notifications);
    }

    @Test
    @DisplayName("Marking preferred tells the team's HR Administrator and the requisition's own HR approver directly")
    void preferredCandidateMarked() {
        user("hr-manager-approver", User.Role.HR_MANAGER);
        requisition.setHrApproverId("hr-manager-approver");

        notifier.preferredCandidateMarked(requisition, "Zinhle Mthethwa");

        verify(notifications).sendInternalNotification(eq("hr-admin"), contains("Preferred candidate marked"),
                contains("Zinhle Mthethwa"), eq(NotificationType.PREFERRED_CANDIDATE_MARKED), any(),
                eq("/requisitions/req-1/compare"), any());
        // The HR approver is told directly even though HR_MANAGER is not the team's HR_ADMINISTRATOR filter.
        verify(notifications).sendInternalNotification(eq("hr-manager-approver"), contains("Preferred candidate marked"),
                contains("Zinhle Mthethwa"), eq(NotificationType.PREFERRED_CANDIDATE_MARKED), any(),
                eq("/requisitions/req-1/compare"), any());
        verifyNoMoreInteractions(notifications);
    }

    @Test
    @DisplayName("Marking preferred with no HR approver set only tells the team")
    void preferredCandidateMarkedNoHrApprover() {
        notifier.preferredCandidateMarked(requisition, "Zinhle Mthethwa");

        verify(notifications).sendInternalNotification(eq("hr-admin"), any(), any(),
                eq(NotificationType.PREFERRED_CANDIDATE_MARKED), any(), any(), any());
        verifyNoMoreInteractions(notifications);
    }

    @Test
    @DisplayName("Marking preferred never breaks the decision, even if notifying fails")
    void preferredCandidateMarkedNeverBreaks() {
        requisition.setHrApproverId("hr-manager-approver");
        when(userRepository.findById("hr-manager-approver")).thenThrow(new RuntimeException("table unavailable"));

        assertDoesNotThrow(() -> notifier.preferredCandidateMarked(requisition, "Zinhle Mthethwa"));
    }

    @Test
    @DisplayName("No team, no requisition, or a failed lookup never breaks the move")
    void neverBreaksTheMove() {
        requisition.setTeamMemberIds(null);
        notifier.candidateMoved(application, null, PipelineStage.FIRST_INTERVIEW);
        when(resolver.resolve(any())).thenReturn(Optional.empty());
        notifier.candidateMoved(application, null, PipelineStage.FIRST_INTERVIEW);
        when(resolver.resolve(any())).thenThrow(new RuntimeException("table unavailable"));
        assertDoesNotThrow(() -> notifier.candidateMoved(application, null, PipelineStage.FIRST_INTERVIEW));
        verifyNoInteractions(notifications);
    }
}
