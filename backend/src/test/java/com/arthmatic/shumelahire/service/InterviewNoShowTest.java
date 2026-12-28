package com.arthmatic.shumelahire.service;

import com.arthmatic.shumelahire.entity.Interview;
import com.arthmatic.shumelahire.entity.InterviewStatus;
import com.arthmatic.shumelahire.repository.ApplicantDataRepository;
import com.arthmatic.shumelahire.repository.ApplicationDataRepository;
import com.arthmatic.shumelahire.repository.InterviewDataRepository;
import com.arthmatic.shumelahire.repository.InterviewFeedbackDataRepository;
import com.arthmatic.shumelahire.repository.JobPostingDataRepository;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.time.LocalDateTime;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Recording that a candidate did not attend.
 *
 * <p>Register #131. {@code InterviewStatus.NO_SHOW} existed, was read exactly once by
 * {@code AnalyticsService}, and was written nowhere — so the {@code no_show_rate} KPI could only ever
 * report 0%. The giveaway was in the enum itself: every other status had a predicate guarding entry
 * to it, and this one had none.
 *
 * <p>The behaviour these pin is deliberately narrow, because the design decision is that marking a
 * no-show and ending a candidacy are two separate acts. This one records a fact and <em>nothing
 * else</em>: no reason, and no change to the application.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class InterviewNoShowTest {

    @Mock private InterviewDataRepository interviewRepository;
    @Mock private ApplicationDataRepository applicationRepository;
    @Mock private ApplicantDataRepository applicantRepository;
    @Mock private JobPostingDataRepository jobPostingRepository;
    @Mock private InterviewFeedbackDataRepository interviewFeedbackRepository;
    @Mock private AuditLogService auditLogService;
    @Mock private NotificationService notificationService;
    @Mock private ApplicationLifecycleGuard applicationLifecycleGuard;
    @Mock private InterviewPanelService interviewPanelService;

    @InjectMocks
    private InterviewService service;

    private Interview interview;

    @BeforeEach
    void setUp() {
        interview = new Interview();
        interview.setId("interview-1");
        interview.setStatus(InterviewStatus.SCHEDULED);
        interview.setDurationMinutes(60);
        // Yesterday: the slot has well and truly passed, which is the population this exists for.
        interview.setScheduledAt(LocalDateTime.now().minusDays(1));
        interview.setCreatedBy("coordinator-1");
        when(interviewRepository.findByIdWithDetails("interview-1")).thenReturn(Optional.of(interview));
        when(interviewRepository.save(any(Interview.class))).thenAnswer(inv -> inv.getArgument(0));
    }

    @Test
    @DisplayName("A passed interview can be recorded as not attended, and is stamped")
    void marksAndStamps() {
        service.markNoShow("interview-1", "panelist-1");

        assertEquals(InterviewStatus.NO_SHOW, interview.getStatus());
        assertNotNull(interview.getNoShowRecordedAt());
    }

    @Test
    @DisplayName("A rescheduled interview can be recorded too — it is the likeliest to be missed")
    void rescheduledCanBeMarked() {
        interview.setStatus(InterviewStatus.RESCHEDULED);

        service.markNoShow("interview-1", "panelist-1");

        assertEquals(InterviewStatus.NO_SHOW, interview.getStatus());
    }

    @Test
    @DisplayName("A no-show cannot be declared before the interview was due to start")
    void cannotBeDeclaredInAdvance() {
        interview.setScheduledAt(LocalDateTime.now().plusDays(2));

        assertThrows(IllegalStateException.class, () -> service.markNoShow("interview-1", "panelist-1"));

        verify(interviewRepository, never()).save(any(Interview.class));
    }

    @Test
    @DisplayName("An interview that already finished or was called off cannot be reinterpreted")
    void settledInterviewsCannotBeMarked() {
        for (InterviewStatus settled : new InterviewStatus[]{
                InterviewStatus.COMPLETED, InterviewStatus.CANCELLED,
                InterviewStatus.IN_PROGRESS, InterviewStatus.NO_SHOW}) {
            interview.setStatus(settled);
            assertThrows(IllegalStateException.class,
                    () -> service.markNoShow("interview-1", "panelist-1"),
                    settled + " must not be convertible into a no-show");
        }
    }

    @Test
    @DisplayName("Marking a no-show leaves the application exactly where it was")
    void theCandidacyIsUntouched() {
        service.markNoShow("interview-1", "panelist-1");

        // The whole design decision in one assertion: a missed interview is not an automatic
        // rejection. Ending the candidacy is a separate act, with a reason, on the rejection route.
        verify(applicationRepository, never()).save(any());
    }

    @Test
    @DisplayName("No reason is recorded, because none is asked for")
    void noReasonIsStored() {
        service.markNoShow("interview-1", "panelist-1");

        assertNull(interview.getCancellationReason());
        assertNull(interview.getPostponementReason());
    }

    @Test
    @DisplayName("The no-show notification is sent, and no cancellation or postponement is faked")
    void theNoShowIsNotified() {
        service.markNoShow("interview-1", "panelist-1");

        verify(notificationService).notifyInterviewNoShow(interview, "panelist-1");
        // Who it reaches is NotificationService's decision and is pinned in
        // InterviewNoShowNotificationTest. What matters here is that the no-show path is used and
        // the candidate is not told their interview was cancelled or postponed instead — those
        // would be false statements about what happened.
        verify(notificationService, never()).notifyInterviewCancelled(any(Interview.class));
        verify(notificationService, never()).notifyInterviewPostponed(any(Interview.class), anyString());
    }

    @Test
    @DisplayName("It is written to the audit trail under its own action")
    void itIsAudited() {
        service.markNoShow("interview-1", "panelist-1");

        verify(auditLogService).logUserAction(
                "panelist-1", "INTERVIEW_NO_SHOW", "Interview", "interview-1", "Candidate did not attend");
    }

    @Test
    @DisplayName("A no-show is not chased for a write-up, and no longer counts as a passed slot")
    void itResolvesTheStallWithoutCreatingAnother() {
        service.markNoShow("interview-1", "panelist-1");

        // The two stalls the interviews page counts. An interview nobody attended has nothing to
        // write up, and is no longer waiting on anybody.
        assertTrue(!interview.requiresFeedback(), "a no-show has no write-up to chase");
        assertTrue(!interview.isOverdue(), "a recorded no-show is resolved, not still stalled");
    }
}
