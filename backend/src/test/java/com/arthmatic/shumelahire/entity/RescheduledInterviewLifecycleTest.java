package com.arthmatic.shumelahire.entity;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A rescheduled interview has to be able to happen.
 *
 * <p>Register #131, defect A. {@code InterviewService.rescheduleInterview} sets
 * {@code status = RESCHEDULED}, but both of the gates that decide what can happen next asked for
 * {@code SCHEDULED} exactly:
 *
 * <ul>
 *   <li>{@code canBeStarted()} — so a rescheduled interview could never be started, and therefore
 *       never completed, never scored and never written up. Moving an interview once made it
 *       permanently unrecordable.</li>
 *   <li>{@code isOverdue()} — so when a rescheduled interview was missed it did not appear in the
 *       interviews page's "Slot passed" figure either. Unrecordable <em>and</em> invisible.</li>
 * </ul>
 *
 * <p>Found while scoping no-show tracking rather than by the audit, and fixed here because a no-show
 * control gated on {@code SCHEDULED} alone would inherit the identical blind spot — and the
 * interviews most likely to be missed are the ones that have already been moved once.
 *
 * <p>Unlike the multipart binding case in {@code DocumentLibraryUploadBindingTest}, nothing here
 * depends on the servlet container or the environment: these are pure entity predicates, so this
 * test is itself the reproduction the plan asked for.
 */
class RescheduledInterviewLifecycleTest {

    private Interview interviewAt(InterviewStatus status, LocalDateTime scheduledAt) {
        Interview interview = new Interview();
        interview.setId("interview-1");
        interview.setStatus(status);
        interview.setScheduledAt(scheduledAt);
        interview.setDurationMinutes(60);
        return interview;
    }

    @Test
    @DisplayName("A rescheduled interview can be started once its new slot arrives")
    void rescheduledInterviewCanBeStarted() {
        // Inside the start window: from 15 minutes before to 30 minutes after the slot.
        Interview interview = interviewAt(InterviewStatus.RESCHEDULED, LocalDateTime.now().minusMinutes(5));

        assertTrue(interview.canBeStarted(),
                "rescheduling an interview made it permanently unstartable, so it could never be "
                        + "completed, scored or written up");
    }

    @Test
    @DisplayName("A scheduled interview is unaffected — the original case still works")
    void scheduledInterviewStillStarts() {
        Interview interview = interviewAt(InterviewStatus.SCHEDULED, LocalDateTime.now().minusMinutes(5));

        assertTrue(interview.canBeStarted());
    }

    @Test
    @DisplayName("A missed rescheduled interview shows as overdue, so the stall is visible")
    void rescheduledInterviewGoesOverdue() {
        Interview interview = interviewAt(InterviewStatus.RESCHEDULED, LocalDateTime.now().minusHours(4));

        assertTrue(interview.isOverdue(),
                "a rescheduled interview that was missed appeared in no stall count at all");
    }

    @Test
    @DisplayName("Neither gate opens before the slot, whichever status the interview is in")
    void neitherGateOpensEarly() {
        LocalDateTime tomorrow = LocalDateTime.now().plusDays(1);

        for (InterviewStatus status : new InterviewStatus[]{
                InterviewStatus.SCHEDULED, InterviewStatus.RESCHEDULED}) {
            Interview interview = interviewAt(status, tomorrow);
            assertFalse(interview.canBeStarted(), status + " should not be startable a day early");
            assertFalse(interview.isOverdue(), status + " should not be overdue a day early");
        }
    }

    @Test
    @DisplayName("A finished or abandoned interview is neither startable nor overdue")
    void settledInterviewsStaySettled() {
        for (InterviewStatus status : new InterviewStatus[]{
                InterviewStatus.COMPLETED, InterviewStatus.CANCELLED, InterviewStatus.NO_SHOW}) {
            Interview interview = interviewAt(status, LocalDateTime.now().minusHours(4));
            assertFalse(interview.canBeStarted(), status + " must not be startable");
            assertFalse(interview.isOverdue(), status + " must not count as a stall");
        }
    }

    @Test
    @DisplayName("A postponed interview is not a stall — it is waiting on a new date, not on attendance")
    void postponedIsNotAStall() {
        Interview interview = interviewAt(InterviewStatus.POSTPONED, LocalDateTime.now().minusHours(4));

        // POSTPONED deliberately has no date yet; counting it as a passed slot would report it as
        // "never started or cancelled" when somebody has in fact already acted on it.
        assertFalse(interview.isOverdue());
        assertFalse(interview.canBeStarted());
    }
}
