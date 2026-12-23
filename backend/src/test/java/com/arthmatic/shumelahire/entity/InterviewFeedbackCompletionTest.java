package com.arthmatic.shumelahire.entity;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Register #90 (end-to-end review): {@code requiresFeedback()}/{@code getFeedbackCount()} used to
 * read {@code feedbacks}, a list nothing ever populated from storage — always empty, so
 * {@code requiresFeedback()} was true for every completed interview forever, and
 * {@code feedbackCount} was always zero. Fixed by having {@code InterviewService.hydrateInterviews}
 * populate both {@code feedbacks} and the new {@code expectedPanelistUserIds} for real, and by
 * comparing the two — "not everyone expected has submitted" — rather than "has anyone at all".
 */
class InterviewFeedbackCompletionTest {

    private static InterviewFeedback feedbackFrom(String userId) {
        InterviewFeedback feedback = new InterviewFeedback();
        feedback.setSubmittedBy(userId);
        return feedback;
    }

    @Test
    @DisplayName("Not completed is never awaiting feedback, regardless of panel or submissions")
    void notCompletedIsNeverAwaiting() {
        Interview interview = new Interview();
        interview.setStatus(InterviewStatus.SCHEDULED);
        interview.setExpectedPanelistUserIds(List.of("a", "b"));

        assertFalse(interview.requiresFeedback());
    }

    @Test
    @DisplayName("Completed with no hydrated panel falls back to 'has anyone submitted at all'")
    void unhydratedFallsBackToAnySubmission() {
        Interview interview = new Interview();
        interview.setStatus(InterviewStatus.COMPLETED);
        // expectedPanelistUserIds left at its default empty list — hydration never ran.

        assertTrue(interview.requiresFeedback(), "no feedback at all is still awaiting");

        interview.setFeedbacks(List.of(feedbackFrom("a")));
        assertFalse(interview.requiresFeedback(), "one submission is enough when the panel is unknown");
    }

    @Test
    @DisplayName("A hydrated panel of two stays awaiting until both have submitted")
    void staysAwaitingUntilEveryExpectedPanelistHasSubmitted() {
        Interview interview = new Interview();
        interview.setStatus(InterviewStatus.COMPLETED);
        interview.setExpectedPanelistUserIds(List.of("a", "b"));

        assertTrue(interview.requiresFeedback());
        assertEquals(0, interview.getFeedbackCount());

        interview.setFeedbacks(List.of(feedbackFrom("a")));
        assertTrue(interview.requiresFeedback(), "b has not submitted yet");
        assertEquals(1, interview.getFeedbackCount());

        interview.setFeedbacks(List.of(feedbackFrom("a"), feedbackFrom("b")));
        assertFalse(interview.requiresFeedback(), "both have now submitted");
        assertEquals(2, interview.getFeedbackCount());
    }
}
