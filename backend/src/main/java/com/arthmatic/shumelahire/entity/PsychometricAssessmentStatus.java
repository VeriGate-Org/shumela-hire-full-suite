package com.arthmatic.shumelahire.entity;

/**
 * Status lifecycle for a {@link PsychometricAssessment}. {@code PENDING_CONSENT} is the only
 * status in which {@link PsychometricAssessmentService#schedule} refuses — every other
 * transition is a plain staff-driven move forward.
 */
public enum PsychometricAssessmentStatus {
    PENDING_CONSENT("Pending Consent", "Blocked until the linked consent form is signed"),
    SCHEDULED("Scheduled", "A date has been set"),
    IN_PROGRESS("In Progress", "The candidate is sitting the assessment"),
    COMPLETED("Completed", "Report received and recorded"),
    CANCELLED("Cancelled", "Withdrawn before completion");

    private final String displayName;
    private final String description;

    PsychometricAssessmentStatus(String displayName, String description) {
        this.displayName = displayName;
        this.description = description;
    }

    public String getDisplayName() { return displayName; }
    public String getDescription() { return description; }

    public boolean isTerminal() {
        return this == COMPLETED || this == CANCELLED;
    }
}
