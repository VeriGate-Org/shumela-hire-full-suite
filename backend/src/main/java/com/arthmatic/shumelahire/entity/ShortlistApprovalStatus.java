package com.arthmatic.shumelahire.entity;

/**
 * Whether a Hiring Manager has signed off on a shortlist decision.
 *
 * <p>Set whenever {@code isShortlisted} is changed to {@code true} — {@code APPROVED}
 * immediately when the Hiring Manager (or an Admin) is the one making the call themselves,
 * {@code PENDING_APPROVAL} when anyone else (Recruiter/HR) made it. {@code REJECTED} is only ever
 * set by the Hiring Manager's own approve/reject action, which also clears {@code isShortlisted}
 * at the same time — a rejected shortlist is simply no longer a shortlist, not a separate fact
 * someone else has to reconcile.
 */
public enum ShortlistApprovalStatus {

    PENDING_APPROVAL("Pending Approval"),
    APPROVED("Approved"),
    REJECTED("Rejected");

    private final String displayName;

    ShortlistApprovalStatus(String displayName) {
        this.displayName = displayName;
    }

    public String getDisplayName() {
        return displayName;
    }
}
