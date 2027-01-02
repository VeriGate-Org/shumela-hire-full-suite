package com.arthmatic.shumelahire.entity;

import java.util.ArrayList;
import java.util.List;

/**
 * One clause of an {@link EmailTemplate} — a plain value object, never queried independently of
 * its template, same rationale {@link ContractClause} documents for itself. Persisted as a JSON
 * array on the owning {@code EmailTemplate} item, not as its own DynamoDB row.
 */
public class EmailClause {

    private EmailClauseType clauseType;

    /** Nullable — a {@link EmailClauseType#DETAILS_BOX}'s own heading, or a
     *  {@link EmailClauseType#PARAGRAPH}'s optional section heading. */
    private String heading;

    /** {@code {{tokenName}}}-style merge fields, resolved at render time. Meaning depends on
     *  {@link #clauseType}: the subject line for {@code SUBJECT}, the paragraph text for
     *  {@code PARAGRAPH}, the button label for {@code CTA_BUTTON}. Unused for {@code DETAILS_BOX}
     *  — see {@link #rows}. */
    private String bodyTemplate;

    /** {@code CTA_BUTTON} only — the {@code {{tokenName}}}-templated href. */
    private String linkTemplate;

    /** {@code DETAILS_BOX} only. */
    private List<EmailDetailRow> rows = new ArrayList<>();

    private Integer sortOrder;

    /** Whether this clause only renders when {@link #conditionKey} matches the render context. */
    private Boolean conditional = false;

    /** Evaluated against the render context (e.g. an {@code ApplicationStatus} name) at render
     *  time — e.g. {@code "STATUS_REJECTED"}. */
    private String conditionKey;

    public EmailClause() {
    }

    public EmailClauseType getClauseType() { return clauseType; }
    public void setClauseType(EmailClauseType clauseType) { this.clauseType = clauseType; }

    public String getHeading() { return heading; }
    public void setHeading(String heading) { this.heading = heading; }

    public String getBodyTemplate() { return bodyTemplate; }
    public void setBodyTemplate(String bodyTemplate) { this.bodyTemplate = bodyTemplate; }

    public String getLinkTemplate() { return linkTemplate; }
    public void setLinkTemplate(String linkTemplate) { this.linkTemplate = linkTemplate; }

    public List<EmailDetailRow> getRows() { return rows; }
    public void setRows(List<EmailDetailRow> rows) { this.rows = rows; }

    public Integer getSortOrder() { return sortOrder; }
    public void setSortOrder(Integer sortOrder) { this.sortOrder = sortOrder; }

    public Boolean getConditional() { return conditional; }
    public void setConditional(Boolean conditional) { this.conditional = conditional; }

    public String getConditionKey() { return conditionKey; }
    public void setConditionKey(String conditionKey) { this.conditionKey = conditionKey; }
}
