package com.arthmatic.shumelahire.entity;

/**
 * One label/value row of an {@link EmailClauseType#DETAILS_BOX} clause — a real nested structure
 * rather than delimited text packed into {@link EmailClause#getBodyTemplate()}, since the whole
 * {@link EmailTemplate#getClauses()} list already round-trips through one JSON column regardless
 * of nesting depth, and the admin editor needs a real repeatable label/value sub-form for this
 * clause type.
 */
public class EmailDetailRow {

    private String label;

    /** {@code {{tokenName}}}-style merge fields, resolved at render time. */
    private String valueTemplate;

    public EmailDetailRow() {
    }

    public EmailDetailRow(String label, String valueTemplate) {
        this.label = label;
        this.valueTemplate = valueTemplate;
    }

    public String getLabel() { return label; }
    public void setLabel(String label) { this.label = label; }

    public String getValueTemplate() { return valueTemplate; }
    public void setValueTemplate(String valueTemplate) { this.valueTemplate = valueTemplate; }
}
