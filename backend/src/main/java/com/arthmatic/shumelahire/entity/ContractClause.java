package com.arthmatic.shumelahire.entity;

/**
 * One clause of a {@link ContractTemplate} — a plain value object, never queried independently
 * of its template, same rationale {@link OfferAmendment} documents for itself. Persisted as a
 * JSON array on the owning {@code ContractTemplate} item, not as its own DynamoDB row.
 */
public class ContractClause {

    private String clauseNumber;

    private String heading;

    /** Plain text with {@code {{tokenName}}}-style merge fields, resolved at render time. */
    private String bodyTemplate;

    private Integer sortOrder;

    /** Whether this clause only renders when {@link #conditionKey} evaluates true for the offer. */
    private Boolean conditional = false;

    /** Evaluated against the offer at render time — today, only {@code "ASR_CLAUSE"} exists. */
    private String conditionKey;

    public ContractClause() {
    }

    public ContractClause(String clauseNumber, String heading, String bodyTemplate, Integer sortOrder,
                           Boolean conditional, String conditionKey) {
        this.clauseNumber = clauseNumber;
        this.heading = heading;
        this.bodyTemplate = bodyTemplate;
        this.sortOrder = sortOrder;
        this.conditional = conditional;
        this.conditionKey = conditionKey;
    }

    public String getClauseNumber() { return clauseNumber; }
    public void setClauseNumber(String clauseNumber) { this.clauseNumber = clauseNumber; }

    public String getHeading() { return heading; }
    public void setHeading(String heading) { this.heading = heading; }

    public String getBodyTemplate() { return bodyTemplate; }
    public void setBodyTemplate(String bodyTemplate) { this.bodyTemplate = bodyTemplate; }

    public Integer getSortOrder() { return sortOrder; }
    public void setSortOrder(Integer sortOrder) { this.sortOrder = sortOrder; }

    public Boolean getConditional() { return conditional; }
    public void setConditional(Boolean conditional) { this.conditional = conditional; }

    public String getConditionKey() { return conditionKey; }
    public void setConditionKey(String conditionKey) { this.conditionKey = conditionKey; }

    /** How many levels deep this clause number is — {@code "14"} is 0, {@code "14.1"} is 1 — so
     *  the renderer knows how far to indent it. */
    public int indentLevel() {
        if (clauseNumber == null) return 0;
        return (int) clauseNumber.chars().filter(c -> c == '.').count();
    }
}
