package com.arthmatic.shumelahire.entity;

import java.time.LocalDateTime;

/**
 * An interviewer asking for an interview to be moved — register #118.
 *
 * <p>Interviewers cannot reschedule, cancel or postpone: each of those emails the candidate in
 * IDC's name, so moving a booking is a coordinator's act. This is how they ask for one.
 *
 * <p>An entity rather than a timestamp on {@link Interview} (the shape {@code requestFeedback}
 * uses) because a request has two actors, an outcome, and can legitimately happen more than once
 * over an interview's life. A notification alone leaves nothing saying a request is outstanding,
 * who dealt with it, or whether it ever landed.
 */
public class RescheduleRequest extends TenantAwareEntity {

    private String id;
    private String interviewId;

    /** The interviewer who asked. */
    private String requestedBy;

    /** Required: a request with no reason cannot be actioned, only guessed at. */
    private String reason;

    /** Optional — "any time that week" is a legitimate request. Advisory, not binding. */
    private LocalDateTime proposedAt;

    private RescheduleRequestStatus status = RescheduleRequestStatus.PENDING;

    /** Why it was declined, or what was done instead. Required on decline. */
    private String decisionNote;

    private String actionedBy;
    private LocalDateTime actionedAt;
    private LocalDateTime createdAt;

    public String getId() { return id; }
    public void setId(String id) { this.id = id; }

    public String getInterviewId() { return interviewId; }
    public void setInterviewId(String interviewId) { this.interviewId = interviewId; }

    public String getRequestedBy() { return requestedBy; }
    public void setRequestedBy(String requestedBy) { this.requestedBy = requestedBy; }

    public String getReason() { return reason; }
    public void setReason(String reason) { this.reason = reason; }

    public LocalDateTime getProposedAt() { return proposedAt; }
    public void setProposedAt(LocalDateTime proposedAt) { this.proposedAt = proposedAt; }

    public RescheduleRequestStatus getStatus() { return status; }
    public void setStatus(RescheduleRequestStatus status) { this.status = status; }

    public String getDecisionNote() { return decisionNote; }
    public void setDecisionNote(String decisionNote) { this.decisionNote = decisionNote; }

    public String getActionedBy() { return actionedBy; }
    public void setActionedBy(String actionedBy) { this.actionedBy = actionedBy; }

    public LocalDateTime getActionedAt() { return actionedAt; }
    public void setActionedAt(LocalDateTime actionedAt) { this.actionedAt = actionedAt; }

    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
}
