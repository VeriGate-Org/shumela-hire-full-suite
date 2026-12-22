package com.arthmatic.shumelahire.entity;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * One question on an {@link InterviewQuestionSet} — register #90. Plain value object, not
 * {@code TenantAwareEntity}: persisted only inside a question set's own JSON list, the same
 * rationale {@link RequisitionCompetency} already uses for its embedded list on {@code Requisition}
 * — never queried independently of the set it belongs to. {@code id} is still assigned (not left to
 * list position) because {@code InterviewQuestionScore} references a question by id, and a set can
 * be reordered or edited without invalidating scores already recorded against a question.
 */
public class InterviewQuestion {

    private String id = UUID.randomUUID().toString();

    private String text;

    private InterviewQuestionCategory category;

    /** Free text in reg-45's competency vocabulary (e.g. "Planning and Organising"); null for
     *  technical/motivational questions, which aren't tied to a named behavioural competency. */
    private String competencyName;

    /** Mirrors the Matrix template's "Essential Competencies: Yes" column. */
    private Boolean essential = false;

    /** The "1.1/1.2/1.3" sub-question pattern under a main behavioural question. */
    private List<String> followUpPrompts = new ArrayList<>();

    private Integer displayOrder;

    public InterviewQuestion() {
    }

    public String getId() { return id; }
    public void setId(String id) { this.id = id; }

    public String getText() { return text; }
    public void setText(String text) { this.text = text; }

    public InterviewQuestionCategory getCategory() { return category; }
    public void setCategory(InterviewQuestionCategory category) { this.category = category; }

    public String getCompetencyName() { return competencyName; }
    public void setCompetencyName(String competencyName) { this.competencyName = competencyName; }

    public Boolean getEssential() { return essential; }
    public void setEssential(Boolean essential) { this.essential = essential == null ? false : essential; }

    public List<String> getFollowUpPrompts() { return followUpPrompts; }
    public void setFollowUpPrompts(List<String> followUpPrompts) {
        this.followUpPrompts = followUpPrompts == null ? new ArrayList<>() : followUpPrompts;
    }

    public Integer getDisplayOrder() { return displayOrder; }
    public void setDisplayOrder(Integer displayOrder) { this.displayOrder = displayOrder; }
}
