package com.arthmatic.shumelahire.entity;

/**
 * Status lifecycle for a {@link ReferenceCheck}. Separate from {@code ConsentRequestStatus} and
 * {@code BackgroundCheckStatus} — this is an in-house workflow with no e-signature envelope and no
 * external provider, so it needs neither of those shapes.
 */
public enum ReferenceCheckStatus {

    PENDING_SEND("Pending Send", "Created, link not yet emailed to the referee"),
    SENT("Sent", "Self-service link emailed to the referee, awaiting their response"),
    COMPLETED("Completed", "Referee (or staff, on the phone path) submitted all answers"),
    EXPIRED("Expired", "The self-service link's token expired before the referee responded");

    private final String displayName;
    private final String description;

    ReferenceCheckStatus(String displayName, String description) {
        this.displayName = displayName;
        this.description = description;
    }

    public String getDisplayName() {
        return displayName;
    }

    public String getDescription() {
        return description;
    }

    public boolean isTerminal() {
        return this == COMPLETED || this == EXPIRED;
    }
}
