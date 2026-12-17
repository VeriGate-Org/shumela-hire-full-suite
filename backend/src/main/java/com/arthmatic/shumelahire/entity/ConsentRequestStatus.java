package com.arthmatic.shumelahire.entity;

/**
 * Status lifecycle for a {@link ConsentRequest}. Splits into two mutually exclusive paths after
 * {@code PENDING_SEND}: the e-signature path ({@code SENT}/{@code SIGNED}/{@code DECLINED}/
 * {@code VOIDED}/{@code EXPIRED}) and the manual carve-out ({@code AWAITING_MANUAL}/
 * {@code MANUALLY_COMPLETED}) for requests that can't go through e-signature (e.g. an
 * institution that requires a wet signature).
 */
public enum ConsentRequestStatus {

    PENDING_SEND("Pending Send", "Created, not yet sent and not flagged for manual handling"),
    SENT("Sent", "Envelope sent to the signer, awaiting their signature"),
    SIGNED("Signed", "Signer completed the e-signature"),
    DECLINED("Declined", "Signer declined to sign"),
    VOIDED("Voided", "Envelope was voided before completion"),
    EXPIRED("Expired", "Provider reported the envelope as expired"),
    AWAITING_MANUAL("Awaiting Manual Completion", "Flagged to be handled outside the system (e.g. wet signature)"),
    MANUALLY_COMPLETED("Manually Completed", "Staff recorded completion of a manually-handled request");

    private final String displayName;
    private final String description;

    ConsentRequestStatus(String displayName, String description) {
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
        return this == SIGNED || this == DECLINED || this == VOIDED || this == EXPIRED || this == MANUALLY_COMPLETED;
    }
}
