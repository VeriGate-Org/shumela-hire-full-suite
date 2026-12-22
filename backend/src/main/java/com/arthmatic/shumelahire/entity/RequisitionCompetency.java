package com.arthmatic.shumelahire.entity;

/**
 * One competency entry on a {@link Requisition} — register #45. Plain value object, not
 * {@code TenantAwareEntity}: persisted only inside a requisition's own JSON list, same rationale
 * {@code OfferAmendment}/{@code ContractClause}-style embedded lists already use elsewhere in this
 * codebase — never queried independently of the requisition it belongs to.
 */
public class RequisitionCompetency {

    private CompetencyCategory category;

    private String competencyName;

    private Boolean required;

    public RequisitionCompetency() {
    }

    public RequisitionCompetency(CompetencyCategory category, String competencyName, Boolean required) {
        this.category = category;
        this.competencyName = competencyName;
        this.required = required;
    }

    public CompetencyCategory getCategory() { return category; }
    public void setCategory(CompetencyCategory category) { this.category = category; }

    public String getCompetencyName() { return competencyName; }
    public void setCompetencyName(String competencyName) { this.competencyName = competencyName; }

    public Boolean getRequired() { return required; }
    public void setRequired(Boolean required) { this.required = required; }
}
