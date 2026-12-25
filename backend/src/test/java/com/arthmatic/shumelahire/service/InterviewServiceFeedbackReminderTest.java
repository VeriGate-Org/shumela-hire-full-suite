package com.arthmatic.shumelahire.service;

import com.arthmatic.shumelahire.entity.Interview;
import com.arthmatic.shumelahire.entity.InterviewFeedback;
import com.arthmatic.shumelahire.entity.InterviewStatus;
import com.arthmatic.shumelahire.entity.NotificationPriority;
import com.arthmatic.shumelahire.entity.NotificationType;
import com.arthmatic.shumelahire.entity.User;
import com.arthmatic.shumelahire.repository.ApplicantDataRepository;
import com.arthmatic.shumelahire.repository.ApplicationDataRepository;
import com.arthmatic.shumelahire.repository.InterviewDataRepository;
import com.arthmatic.shumelahire.repository.InterviewFeedbackDataRepository;
import com.arthmatic.shumelahire.repository.JobPostingDataRepository;
import com.arthmatic.shumelahire.repository.UserDataRepository;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.InjectMocks;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * Register #110-adjacent: the automatic version of the "Chase write-ups" button (#106/#511) — an
 * audit found nothing ever auto-chased a panelist or told HR/Admin a write-up was overdue; both
 * were entirely manual. {@code chaseAfterDays} is the one configurable number governing both the
 * panelist chase and the HR/Admin digest, per the user's explicit ask.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class InterviewServiceFeedbackReminderTest {

    @Mock private InterviewDataRepository interviewRepository;
    @Mock private ApplicationDataRepository applicationRepository;
    @Mock private ApplicantDataRepository applicantRepository;
    @Mock private JobPostingDataRepository jobPostingRepository;
    @Mock private InterviewFeedbackDataRepository interviewFeedbackRepository;
    @Mock private AuditLogService auditLogService;
    @Mock private NotificationService notificationService;
    @Mock private InterviewPanelService interviewPanelService;
    @Mock private UserDataRepository userRepository;

    @InjectMocks
    private InterviewService service;

    private static final int CHASE_AFTER_DAYS = 3;

    /** Captured fresh per test rather than hardcoded, so this never depends on the system clock
     *  reading a particular date — only on the (generous, non-boundary) offsets below. */
    private LocalDateTime now;

    @BeforeEach
    void setUp() {
        now = LocalDateTime.now();
        ReflectionTestUtils.setField(service, "chaseAfterDays", CHASE_AFTER_DAYS);

        // Nobody has an extra panel member in these fixtures — expectedPanelistUserIds comes from
        // each interview's own interviewerId alone.
        when(interviewPanelService.getPanelForInterview(anyString())).thenReturn(List.of());

        User hrManager = new User();
        hrManager.setId("hr-1");
        User admin = new User();
        admin.setId("admin-1");
        when(userRepository.findByRole(User.Role.HR_MANAGER)).thenReturn(List.of(hrManager));
        when(userRepository.findByRole(User.Role.ADMIN)).thenReturn(List.of(admin));
    }

    private Interview completedInterview(String id, String interviewerId, LocalDateTime completedAt,
                                          LocalDateTime feedbackRequestedAt) {
        Interview interview = new Interview();
        interview.setId(id);
        interview.setStatus(InterviewStatus.COMPLETED);
        interview.setInterviewerId(interviewerId);
        interview.setCompletedAt(completedAt);
        interview.setFeedbackRequestedAt(feedbackRequestedAt);
        when(interviewFeedbackRepository.findByInterviewIdOrderBySubmittedAtDesc(id)).thenReturn(List.of());
        when(interviewRepository.findByIdWithDetails(id)).thenReturn(Optional.of(interview));
        return interview;
    }

    @Test
    @DisplayName("chases a newly-overdue interview that has never been chased before")
    void chasesNewlyOverdueInterview() {
        Interview overdue = completedInterview("iv-new", "panelist-1",
                now.minusDays(5), null);
        when(interviewRepository.findAll()).thenReturn(List.of(overdue));

        service.sendOverdueFeedbackReminders();

        verify(notificationService).notifyInterviewFeedbackRequested(eq(overdue), eq(java.util.Set.of("panelist-1")));
        assertThat(overdue.getFeedbackRequestedAt()).isNotNull();
    }

    @Test
    @DisplayName("re-chases an interview last chased long enough ago")
    void rechasesAfterCooldownElapses() {
        Interview staleChase = completedInterview("iv-stale", "panelist-2",
                now.minusDays(10), now.minusDays(4));
        when(interviewRepository.findAll()).thenReturn(List.of(staleChase));

        service.sendOverdueFeedbackReminders();

        verify(notificationService).notifyInterviewFeedbackRequested(eq(staleChase), eq(java.util.Set.of("panelist-2")));
    }

    @Test
    @DisplayName("does not re-chase an interview chased within the cooldown, but still digests it")
    void doesNotRechaseWithinCooldown() {
        Interview recentlyChased = completedInterview("iv-recent", "panelist-3",
                now.minusDays(5), now.minusDays(1));
        when(interviewRepository.findAll()).thenReturn(List.of(recentlyChased));

        service.sendOverdueFeedbackReminders();

        verify(notificationService, never()).notifyInterviewFeedbackRequested(any(), any());
        verify(notificationService).sendInternalNotification(eq("hr-1"), anyString(), anyString(),
                eq(NotificationType.INTERVIEW_FEEDBACK_OVERDUE), eq(NotificationPriority.HIGH));
        verify(notificationService).sendInternalNotification(eq("admin-1"), anyString(), anyString(),
                eq(NotificationType.INTERVIEW_FEEDBACK_OVERDUE), eq(NotificationPriority.HIGH));
    }

    @Test
    @DisplayName("leaves an interview alone until it has actually waited chaseAfterDays")
    void ignoresInterviewsNotYetOverdue() {
        Interview tooSoon = completedInterview("iv-fresh", "panelist-4",
                now.minusDays(1), null);
        when(interviewRepository.findAll()).thenReturn(List.of(tooSoon));

        service.sendOverdueFeedbackReminders();

        verify(notificationService, never()).notifyInterviewFeedbackRequested(any(), any());
        verify(notificationService, never()).sendInternalNotification(
                anyString(), anyString(), anyString(), eq(NotificationType.INTERVIEW_FEEDBACK_OVERDUE), any());
    }

    @Test
    @DisplayName("sends no digest at all when nothing is overdue")
    void noDigestWhenNothingOverdue() {
        when(interviewRepository.findAll()).thenReturn(List.of());

        service.sendOverdueFeedbackReminders();

        verifyNoInteractions(userRepository);
        verify(notificationService, never()).sendInternalNotification(
                anyString(), anyString(), anyString(), any(), any());
    }

    @Test
    @DisplayName("an interview with feedback already fully filed is not chased or digested")
    void skipsInterviewsAlreadyWrittenUp() {
        Interview done = completedInterview("iv-done", "panelist-5", now.minusDays(5), null);
        InterviewFeedback feedback = new InterviewFeedback();
        feedback.setSubmittedBy("panelist-5");
        when(interviewFeedbackRepository.findByInterviewIdOrderBySubmittedAtDesc("iv-done"))
                .thenReturn(List.of(feedback));
        when(interviewRepository.findAll()).thenReturn(List.of(done));

        service.sendOverdueFeedbackReminders();

        verify(notificationService, never()).notifyInterviewFeedbackRequested(any(), any());
        verify(notificationService, never()).sendInternalNotification(
                anyString(), anyString(), anyString(), eq(NotificationType.INTERVIEW_FEEDBACK_OVERDUE), any());
    }
}
