package com.arthmatic.shumelahire.entity;

import java.time.LocalDateTime;
import java.util.List;

/**
 * The fixed, ordered set of questions asked on every {@link ReferenceCheck} for a tenant —
 * satisfies the signed SLA's Response Handling clause ("maintain consistent formatting across
 * business units [template agreed at inception]"). One active template per tenant; no versioning
 * — {@link ReferenceCheckResponse} already snapshots question text at send time, so editing this
 * template never rewrites what an already-answered record appears to have asked.
 */
public class ReferenceCheckTemplate extends TenantAwareEntity {

    private String id;

    private List<String> questions;

    private String updatedByUserId;

    private LocalDateTime updatedAt;

    private LocalDateTime createdAt;

    public ReferenceCheckTemplate() {
        this.createdAt = LocalDateTime.now();
    }

    public String getId() { return id; }
    public void setId(String id) { this.id = id; }

    public List<String> getQuestions() { return questions; }
    public void setQuestions(List<String> questions) { this.questions = questions; }

    public String getUpdatedByUserId() { return updatedByUserId; }
    public void setUpdatedByUserId(String updatedByUserId) { this.updatedByUserId = updatedByUserId; }

    public LocalDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(LocalDateTime updatedAt) { this.updatedAt = updatedAt; }

    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }

    /** The default question set a brand-new tenant starts with, until an admin edits it. */
    public static List<String> defaultQuestions() {
        return List.of(
                "How long, and in what capacity, have you known the candidate?",
                "What were the candidate's main responsibilities in their role?",
                "How would you describe the candidate's strengths?",
                "Were there any areas where the candidate needed to improve?",
                "Would you re-employ or recommend this candidate? Why or why not?"
        );
    }
}
