package com.arthmatic.shumelahire.service;

import com.arthmatic.shumelahire.entity.Application;
import com.arthmatic.shumelahire.entity.JobPosting;
import com.arthmatic.shumelahire.entity.Requisition;
import com.arthmatic.shumelahire.entity.ShortlistScore;
import com.arthmatic.shumelahire.entity.User;
import com.arthmatic.shumelahire.repository.ApplicationDataRepository;
import com.arthmatic.shumelahire.repository.JobPostingDataRepository;
import com.arthmatic.shumelahire.repository.RequisitionDataRepository;
import com.arthmatic.shumelahire.repository.ShortlistScoreDataRepository;
import com.arthmatic.shumelahire.repository.UserDataRepository;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Optional;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Nobody was told when a shortlist needed a Hiring Manager's sign-off, or when they acted on one
 * — this is the wiring for both directions, on top of the approval rule itself (covered in
 * {@link ShortlistingApprovalTest}).
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class ShortlistingApprovalNotificationsTest {

    @Mock private ShortlistScoreDataRepository shortlistScoreRepository;
    @Mock private ApplicationDataRepository applicationRepository;
    @Mock private JobPostingDataRepository jobPostingRepository;
    @Mock private RequisitionDataRepository requisitionRepository;
    @Mock private UserDataRepository userRepository;
    @Mock private AuditLogService auditLogService;
    @Mock private ApplicationLifecycleGuard applicationLifecycleGuard;
    @Mock private NotificationService notificationService;

    private ShortlistingService service;

    @BeforeEach
    void setUp() {
        service = new ShortlistingService();
        ReflectionTestUtils.setField(service, "shortlistScoreRepository", shortlistScoreRepository);
        ReflectionTestUtils.setField(service, "applicationRepository", applicationRepository);
        ReflectionTestUtils.setField(service, "jobPostingRepository", jobPostingRepository);
        ReflectionTestUtils.setField(service, "requisitionRepository", requisitionRepository);
        ReflectionTestUtils.setField(service, "userRepository", userRepository);
        ReflectionTestUtils.setField(service, "auditLogService", auditLogService);
        ReflectionTestUtils.setField(service, "applicationLifecycleGuard", applicationLifecycleGuard);
        ReflectionTestUtils.setField(service, "notificationService", notificationService);
    }

    private ShortlistScore scoreFor(String scoreId, Application application) {
        ShortlistScore score = new ShortlistScore();
        score.setId(scoreId);
        score.setApplication(application);
        when(shortlistScoreRepository.findById(scoreId)).thenReturn(Optional.of(score));
        when(shortlistScoreRepository.save(any(ShortlistScore.class))).thenAnswer(inv -> inv.getArgument(0));
        return score;
    }

    private Application applicationWith(String id, String jobPostingId, String candidateName) {
        Application application = new Application();
        application.setId(id);
        application.setJobPostingId(jobPostingId);
        application.setCandidateName(candidateName);
        return application;
    }

    // ── Recruiter override → Hiring Manager notified ──────────────────────────────

    @Test
    @DisplayName("A Recruiter's shortlist notifies the requisition's Hiring Manager that approval is needed")
    void recruiterOverrideNotifiesHiringManager() {
        Application application = applicationWith("app-1", "job-1", "Thandi Nkosi");
        scoreFor("score-1", application);
        when(applicationRepository.findById("app-1")).thenReturn(Optional.of(application));
        when(userRepository.findById("recruiter-1"))
                .thenReturn(Optional.of(userWithRole(User.Role.RECRUITER)));

        JobPosting posting = new JobPosting();
        posting.setId("job-1");
        posting.setRequisitionId("req-1");
        posting.setTitle("Investment Analyst");
        when(jobPostingRepository.findById("job-1")).thenReturn(Optional.of(posting));

        Requisition requisition = new Requisition();
        requisition.setId("req-1");
        requisition.setHiringManagerId("hm-1");
        when(requisitionRepository.findById("req-1")).thenReturn(Optional.of(requisition));

        service.overrideShortlistDecision("score-1", true, "Strong fit", "recruiter-1");

        verify(notificationService).notifyShortlistApprovalRequired("hm-1", "Thandi Nkosi", "Investment Analyst");
    }

    @Test
    @DisplayName("A Hiring Manager approving their own shortlist call notifies nobody — there is no one else to tell")
    void selfApprovalNotifiesNobody() {
        Application application = applicationWith("app-1", "job-1", "Thandi Nkosi");
        scoreFor("score-1", application);
        when(applicationRepository.findById("app-1")).thenReturn(Optional.of(application));
        when(userRepository.findById("hm-1"))
                .thenReturn(Optional.of(userWithRole(User.Role.HIRING_MANAGER)));

        service.overrideShortlistDecision("score-1", true, "I want to see this one", "hm-1");

        verifyNoInteractions(notificationService);
    }

    @Test
    @DisplayName("No linked requisition, or no assigned Hiring Manager, means no notification — not an error")
    void noResolvableHiringManagerIsSilent() {
        Application application = applicationWith("app-1", "job-1", "Thandi Nkosi");
        scoreFor("score-1", application);
        when(applicationRepository.findById("app-1")).thenReturn(Optional.of(application));
        when(userRepository.findById("recruiter-1"))
                .thenReturn(Optional.of(userWithRole(User.Role.RECRUITER)));

        JobPosting posting = new JobPosting();
        posting.setId("job-1");
        posting.setTitle("Investment Analyst");
        // No requisitionId set — a posting not linked to any requisition.
        when(jobPostingRepository.findById("job-1")).thenReturn(Optional.of(posting));

        service.overrideShortlistDecision("score-1", true, "Strong fit", "recruiter-1");

        verifyNoInteractions(notificationService);
    }

    // ── Hiring Manager approve/reject → requester notified back ──────────────────────────────

    @Test
    @DisplayName("Approving notifies whoever made the original pending shortlist call")
    void approvingNotifiesTheRequester() {
        Application application = applicationWith("app-1", "job-1", "Thandi Nkosi");
        ShortlistScore score = scoreFor("score-1", application);
        score.setRequestedBy("recruiter-1");
        when(applicationRepository.findById("app-1")).thenReturn(Optional.of(application));

        JobPosting posting = new JobPosting();
        posting.setId("job-1");
        posting.setTitle("Investment Analyst");
        when(jobPostingRepository.findById("job-1")).thenReturn(Optional.of(posting));

        service.recordHiringManagerApproval("score-1", true, null, "hm-1");

        verify(notificationService).notifyShortlistApproved("recruiter-1", "Thandi Nkosi", "Investment Analyst");
        verify(notificationService, never()).notifyShortlistRejected(any(), any(), any(), any());
    }

    @Test
    @DisplayName("Rejecting notifies the requester too, carrying the stated reason")
    void rejectingNotifiesTheRequesterWithReason() {
        Application application = applicationWith("app-1", "job-1", "Thandi Nkosi");
        ShortlistScore score = scoreFor("score-1", application);
        score.setRequestedBy("recruiter-1");
        when(applicationRepository.findById("app-1")).thenReturn(Optional.of(application));

        JobPosting posting = new JobPosting();
        posting.setId("job-1");
        posting.setTitle("Investment Analyst");
        when(jobPostingRepository.findById("job-1")).thenReturn(Optional.of(posting));

        service.recordHiringManagerApproval("score-1", false, "Not aligned with the brief", "hm-1");

        verify(notificationService).notifyShortlistRejected(
                "recruiter-1", "Thandi Nkosi", "Investment Analyst", "Not aligned with the brief");
    }

    @Test
    @DisplayName("Nothing to notify when the score was never pending anyone's request")
    void approvalWithNoRequesterNotifiesNobody() {
        Application application = applicationWith("app-1", "job-1", "Thandi Nkosi");
        scoreFor("score-1", application);
        when(applicationRepository.findById("app-1")).thenReturn(Optional.of(application));

        service.recordHiringManagerApproval("score-1", true, null, "hm-1");

        verifyNoInteractions(notificationService);
    }

    private User userWithRole(User.Role role) {
        User user = new User();
        user.setRole(role);
        return user;
    }
}
