package com.arthmatic.shumelahire.entity;

import java.time.LocalDateTime;

/**
 * A real, resolvable panelist assigned to an {@link Interview} — register #90. Replaces
 * {@code Interview.additionalInterviewers} (a free-text, comma-separated name string with no
 * captured email) as the source of truth for who beyond the primary interviewer is on the panel.
 */
public class InterviewPanelMember extends TenantAwareEntity {

    private String id;
    private String interviewId;
    private String userId;
    private InterviewPanelRole role = InterviewPanelRole.MEMBER;
    private LocalDateTime invitedAt;
    private LocalDateTime confirmedAt;
    private LocalDateTime createdAt;

    public String getId() { return id; }
    public void setId(String id) { this.id = id; }

    public String getInterviewId() { return interviewId; }
    public void setInterviewId(String interviewId) { this.interviewId = interviewId; }

    public String getUserId() { return userId; }
    public void setUserId(String userId) { this.userId = userId; }

    public InterviewPanelRole getRole() { return role; }
    public void setRole(InterviewPanelRole role) { this.role = role; }

    public LocalDateTime getInvitedAt() { return invitedAt; }
    public void setInvitedAt(LocalDateTime invitedAt) { this.invitedAt = invitedAt; }

    public LocalDateTime getConfirmedAt() { return confirmedAt; }
    public void setConfirmedAt(LocalDateTime confirmedAt) { this.confirmedAt = confirmedAt; }

    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
}
