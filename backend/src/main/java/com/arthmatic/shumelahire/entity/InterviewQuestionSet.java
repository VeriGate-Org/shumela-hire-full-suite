package com.arthmatic.shumelahire.entity;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * A named, reusable group of {@link InterviewQuestion}s — register #90. Gives the AI interview
 * question generator (previously mounted with no {@code onApply} handler — see the register #90
 * plan's Context) somewhere to actually save its output, and gives panelists a real question set to
 * score an interview against instead of free-text {@code Interview.questions}/{@code .answers}.
 */
public class InterviewQuestionSet extends TenantAwareEntity {

    private String id;

    private String title;

    /** Null means a reusable generic set, not tied to one role. */
    private String requisitionId;

    private List<InterviewQuestion> questions = new ArrayList<>();

    private Boolean isActive = true;

    private String createdBy;

    private LocalDateTime createdAt;

    private LocalDateTime updatedAt;

    public String getId() { return id; }
    public void setId(String id) { this.id = id; }

    public String getTitle() { return title; }
    public void setTitle(String title) { this.title = title; }

    public String getRequisitionId() { return requisitionId; }
    public void setRequisitionId(String requisitionId) { this.requisitionId = requisitionId; }

    public List<InterviewQuestion> getQuestions() { return questions; }
    public void setQuestions(List<InterviewQuestion> questions) {
        this.questions = questions == null ? new ArrayList<>() : questions;
    }

    public Boolean getIsActive() { return isActive; }
    public void setIsActive(Boolean isActive) { this.isActive = isActive == null ? true : isActive; }

    public String getCreatedBy() { return createdBy; }
    public void setCreatedBy(String createdBy) { this.createdBy = createdBy; }

    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }

    public LocalDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(LocalDateTime updatedAt) { this.updatedAt = updatedAt; }
}
