package com.arthmatic.shumelahire.entity;

import java.time.LocalDateTime;

/**
 * A single field changed on an offer after it had already moved past the normal edit window.
 *
 * <p>{@code OfferStatus.canBeEdited()} only permits changes while an offer is {@code DRAFT} or
 * {@code UNDER_NEGOTIATION} — there was, until this existed, no path at all to change an
 * {@code APPROVED} or later offer, logged or otherwise. This is that path: narrow, and recorded.
 *
 * <p>Persisted as JSON on the offer record rather than as a separate item, same rationale as
 * {@link RequisitionApproval}: this history is small, bounded by how often an approved offer is
 * actually amended, and is never read independently of its offer.
 */
public class OfferAmendment {

    private String fieldChanged;

    private String before;

    private String after;

    private String reason;

    private String amendedByUserId;

    private String amendedByName;

    private LocalDateTime timestamp;

    public OfferAmendment() {
    }

    public OfferAmendment(String fieldChanged, String before, String after, String reason,
                           String amendedByUserId, String amendedByName) {
        this.fieldChanged = fieldChanged;
        this.before = before;
        this.after = after;
        this.reason = reason;
        this.amendedByUserId = amendedByUserId;
        this.amendedByName = amendedByName;
        this.timestamp = LocalDateTime.now();
    }

    public String getFieldChanged() {
        return fieldChanged;
    }

    public void setFieldChanged(String fieldChanged) {
        this.fieldChanged = fieldChanged;
    }

    public String getBefore() {
        return before;
    }

    public void setBefore(String before) {
        this.before = before;
    }

    public String getAfter() {
        return after;
    }

    public void setAfter(String after) {
        this.after = after;
    }

    public String getReason() {
        return reason;
    }

    public void setReason(String reason) {
        this.reason = reason;
    }

    public String getAmendedByUserId() {
        return amendedByUserId;
    }

    public void setAmendedByUserId(String amendedByUserId) {
        this.amendedByUserId = amendedByUserId;
    }

    public String getAmendedByName() {
        return amendedByName;
    }

    public void setAmendedByName(String amendedByName) {
        this.amendedByName = amendedByName;
    }

    public LocalDateTime getTimestamp() {
        return timestamp;
    }

    public void setTimestamp(LocalDateTime timestamp) {
        this.timestamp = timestamp;
    }
}
