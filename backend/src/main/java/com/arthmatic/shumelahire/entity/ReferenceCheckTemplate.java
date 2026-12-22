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

    /**
     * The default question set a brand-new tenant starts with, until an admin edits it — IDC's own
     * "Employment Reference Check" template (March 2024), not a generic paraphrase of it. The
     * template's compound items (e.g. employment verification bundled with why the candidate is
     * leaving) are split into standalone questions, since this form asks each one directly rather
     * than letting an interviewer merge them conversationally as the paper form assumes.
     */
    public static List<String> defaultQuestions() {
        return List.of(
                "How do you know the candidate, and what is your relationship with them?",
                "How long have you worked with the candidate?",
                "Can you verify the candidate's employment, job title, and main responsibilities?",
                "Why does/did the candidate want to leave this role?",
                "What are the candidate's biggest strengths and weaknesses?",
                "What is it like to work with the candidate, in terms of skills and behavioural attributes?",
                "What advice would you give to manage the candidate and get the best out of them?",
                "Did the candidate get along with co-workers and management?",
                "Has there been a disciplinary sanction or disciplinary enquiry against this candidate "
                        + "during their employment?",
                "Did the candidate supervise other employees, and how effectively — how would those "
                        + "employees describe their management style?",
                "How would you describe the candidate's performance review history — strengths, "
                        + "weaknesses, and areas noted as needing improvement?",
                "Would you rehire this candidate if you could?",
                "Is there anything you haven't been asked that you'd like to share about the candidate?"
        );
    }
}
