package com.arthmatic.shumelahire.entity;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Postponing has to be reversible, or it is a trap.
 *
 * <p>Postpone takes an interview off the calendar when the replacement date is not known yet;
 * reschedule is how it comes back. {@code Interview.canBeRescheduled()} required
 * {@code SCHEDULED}, while {@code InterviewStatus.canBeRescheduled()} said
 * {@code SCHEDULED || POSTPONED} — the service checks the former, so the lifecycle the latter
 * describes could not happen. A postponed interview could never be given a new time, and the
 * calendar's Reschedule button, which reads this flag, stayed hidden on exactly those.
 */
class PostponeThenRescheduleTest {

    private Interview interview(InterviewStatus status, LocalDateTime scheduledAt) {
        Interview interview = new Interview();
        interview.setStatus(status);
        interview.setScheduledAt(scheduledAt);
        return interview;
    }

    @Test
    @DisplayName("A postponed interview can be rescheduled, even though its old date has passed")
    void postponedCanComeBack() {
        // The stale date is the normal case: it is whatever it was before being pulled.
        assertTrue(interview(InterviewStatus.POSTPONED, LocalDateTime.now().minusDays(9)).canBeRescheduled());
        assertTrue(interview(InterviewStatus.POSTPONED, LocalDateTime.now().plusDays(9)).canBeRescheduled());
    }

    @Test
    @DisplayName("The two-hours-notice rule still guards a live booking")
    void scheduledStillNeedsNotice() {
        assertTrue(interview(InterviewStatus.SCHEDULED, LocalDateTime.now().plusDays(3)).canBeRescheduled());
        assertFalse(interview(InterviewStatus.SCHEDULED, LocalDateTime.now().plusMinutes(30)).canBeRescheduled(),
                "an interview about to start should not be moved out from under the people attending it");
        assertFalse(interview(InterviewStatus.SCHEDULED, LocalDateTime.now().minusDays(1)).canBeRescheduled());
    }

    @Test
    @DisplayName("Settled interviews stay settled")
    void settledStaysSettled() {
        for (InterviewStatus status : new InterviewStatus[]{
                InterviewStatus.COMPLETED, InterviewStatus.CANCELLED, InterviewStatus.NO_SHOW}) {
            assertFalse(interview(status, LocalDateTime.now().plusDays(3)).canBeRescheduled(),
                    status + " should not be reschedulable");
        }
    }

    @Test
    @DisplayName("A missing date does not throw")
    void nullScheduledAtIsSafe() {
        assertFalse(interview(InterviewStatus.SCHEDULED, null).canBeRescheduled());
    }

    @Test
    @DisplayName("The entity and the enum now agree on which statuses may be rescheduled")
    void entityAndEnumAgree() {
        for (InterviewStatus status : InterviewStatus.values()) {
            boolean entitySays = interview(status, LocalDateTime.now().plusDays(3)).canBeRescheduled();
            assertTrue(entitySays == status.canBeRescheduled(),
                    status + ": entity says " + entitySays + ", enum says " + status.canBeRescheduled());
        }
    }
}
