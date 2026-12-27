package com.arthmatic.shumelahire.entity;

public enum InterviewStatus {
    SCHEDULED("Scheduled"),
    RESCHEDULED("Rescheduled"),
    IN_PROGRESS("In Progress"),
    COMPLETED("Completed"),
    CANCELLED("Cancelled"),
    NO_SHOW("No Show"),
    POSTPONED("Postponed");

    private final String displayName;

    InterviewStatus(String displayName) {
        this.displayName = displayName;
    }

    public String getDisplayName() {
        return displayName;
    }

    public boolean isActive() {
        return this == SCHEDULED || this == RESCHEDULED || this == IN_PROGRESS;
    }

    public boolean isCompleted() {
        return this == COMPLETED;
    }

    public boolean canBeRescheduled() {
        return this == SCHEDULED || this == POSTPONED;
    }

    public boolean canBeCancelled() {
        return this == SCHEDULED || this == RESCHEDULED || this == POSTPONED;
    }

    public boolean canBePostponed() {
        return this == SCHEDULED || this == RESCHEDULED;
    }

    public boolean canBeStarted() {
        return isAwaitingAttendance();
    }

    /**
     * Booked, and nobody has turned up to it yet — the two states an interview sits in while it is
     * still waiting on the people who are meant to attend.
     *
     * <p>Register #131. This concept existed implicitly as the literal {@code == SCHEDULED}, written
     * out separately in {@code canBeStarted()}, {@code Interview.isOverdue()} and
     * {@code Interview.isUpcoming()} — and {@code RESCHEDULED} was missing from all three. Moving an
     * interview therefore made it unstartable (so never completable, scorable or writable-up),
     * invisible to the interviews page's "Slot passed" figure, and — through {@code isUpcoming()} —
     * ineligible for its own reminder, so the candidate was never told about the new time.
     *
     * <p>{@code IN_PROGRESS} is excluded: it has already been started, and somebody has already
     * attended. {@code POSTPONED} is excluded too — it has no date to be late for, and counting it
     * as a passed slot would report it as "never started or cancelled" when it has in fact been
     * acted on.
     */
    public boolean isAwaitingAttendance() {
        return this == SCHEDULED || this == RESCHEDULED;
    }

    /**
     * Whether the interview can be recorded as one the candidate did not attend.
     *
     * <p>Register #131. {@code NO_SHOW} was the only status in this enum with no predicate guarding
     * entry to it, which is what gave it away: nobody forgot the control, it was never started. The
     * status was read exactly once in the whole codebase, by {@code AnalyticsService}, and written
     * nowhere — so the {@code no_show_rate} KPI could only ever report 0%.
     *
     * <p>The time half of the rule lives on {@link Interview}, which is the only place that knows
     * when the slot was.
     */
    public boolean canBeMarkedNoShow() {
        return isAwaitingAttendance();
    }

    public boolean canBeCompleted() {
        return this == IN_PROGRESS;
    }

    public boolean requiresFeedback() {
        return this == COMPLETED;
    }
}