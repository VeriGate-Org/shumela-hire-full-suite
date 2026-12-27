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
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Cancelling and postponing an interview both have to say why — and the reason has to survive.
 *
 * <p>Register #126. Two separate defects met in the same place:
 *
 * <ul>
 *   <li>The reason was <b>required but discarded</b> on postpone. {@code postponeInterview} has
 *       always taken a mandatory {@code reason}, written it into the audit-log string and the
 *       notification body, and never onto the interview — so a coordinator opening the record saw a
 *       postponed interview with no stated reason anywhere, while the API had insisted on one.</li>
 *   <li>The reason was <b>fabricated</b> on cancel. {@code @RequestParam String reason} is
 *       satisfied by an empty string, and the panel sent {@code cancelReason || 'Cancelled'} — so a
 *       blank box became a literal that is persisted as {@code cancellationReason} and emailed to
 *       the candidate and every panellist as the reason their interview was called off.</li>
 * </ul>
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class InterviewBookingReasonTest {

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
        interview.setScheduledAt(LocalDateTime.now().plusDays(3));
        // getInterviewById reads through findByIdWithDetails, not findById.
        when(interviewRepository.findByIdWithDetails("interview-1")).thenReturn(Optional.of(interview));
        when(interviewRepository.save(any(Interview.class))).thenAnswer(inv -> inv.getArgument(0));
    }

    @Test
    @DisplayName("A postponement records its reason on the interview, not only in the audit log")
    void postponementReasonReachesTheRecord() {
        service.postponeInterview("interview-1", "Panel chair called to a board meeting", "hr-1");

        assertEquals("Panel chair called to a board meeting", interview.getPostponementReason(),
                "the endpoint required this reason and then kept it nowhere the record could show it");
        assertEquals(InterviewStatus.POSTPONED, interview.getStatus());
    }

    @Test
    @DisplayName("Postponing with no reason is refused, and nothing is saved")
    void postponingWithoutAReasonIsRefused() {
        IllegalArgumentException thrown = assertThrows(IllegalArgumentException.class, () ->
                service.postponeInterview("interview-1", null, "hr-1"));

        assertTrue(thrown.getMessage().contains("reason is required"), thrown.getMessage());
        verify(interviewRepository, never()).save(any(Interview.class));
    }

    @Test
    @DisplayName("A cancellation records the reason it was given")
    void cancellationReasonIsStored() {
        service.cancelInterview("interview-1", "Candidate accepted another offer", "hr-1");

        assertEquals("Candidate accepted another offer", interview.getCancellationReason());
        assertEquals(InterviewStatus.CANCELLED, interview.getStatus());
    }

    @Test
    @DisplayName("Cancelling with a blank reason is refused rather than defaulted to 'Cancelled'")
    void blankCancellationIsRefusedNotDefaulted() {
        // The empty string is what `@RequestParam String reason` actually permits, and what the
        // panel's blank input used to send before it was defaulted client-side.
        assertThrows(IllegalArgumentException.class, () ->
                service.cancelInterview("interview-1", "", "hr-1"));
        assertThrows(IllegalArgumentException.class, () ->
                service.cancelInterview("interview-1", "   ", "hr-1"));

        verify(interviewRepository, never()).save(any(Interview.class));
        // Nothing was told to the candidate either — the notification quotes this reason.
        verify(notificationService, never()).notifyInterviewCancelled(any(Interview.class));
    }

    @Test
    @DisplayName("The cancellation reason is never the literal the panel used to default to")
    void theOldLiteralIsGone() {
        service.cancelInterview("interview-1", "Requisition withdrawn", "hr-1");

        assertEquals("Requisition withdrawn", interview.getCancellationReason());
        // Guards the specific regression: a reintroduced `|| 'Cancelled'` anywhere on this path
        // would show up here as soon as a real reason stopped winning.
        assertTrue(!"Cancelled".equals(interview.getCancellationReason()));
    }
}
