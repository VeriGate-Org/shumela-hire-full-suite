package com.arthmatic.shumelahire.entity;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.time.LocalDateTime;

/**
 * One permitted value in one tenant's reference list.
 *
 * <p>Register #139. Arthur, on finding that almost every piece of IDC's reference data lands in a
 * free-text {@code String}: <em>"they should all become controlled lists"</em>.
 *
 * <p><b>One entity, not six.</b> Job grades, departments, work locations, contract types and
 * sourcing channels all want the same five behaviours — list, order, retire, nest, scope to a
 * tenant. Six near-identical entities would mean six repositories, six sets of endpoints and six
 * admin screens for one behaviour, and the sixth would drift from the first.
 *
 * <p><b>Fields keep holding the value, not a foreign key.</b> {@code Requisition.jobGrade} stays a
 * {@code String} holding {@code "P-Band"} rather than becoming {@code jobGradeId}. Existing records
 * keep working without a backfill, reports and exports keep reading something human-readable
 * instead of joining, and a grade retired from the list does not orphan the history that used it —
 * which matters for a trail that has to explain a decision taken two years ago. The list constrains
 * <em>entry</em>, not storage.
 */
public class ReferenceValue extends TenantAwareEntity {

    private String id;

    @NotNull(message = "A reference value belongs to a list")
    private ReferenceListType listType;

    /** What is stored on the record — "P-Band", "Sandton". Unique per list per tenant. */
    @NotBlank(message = "A reference value is required")
    private String value;

    /** What a reader sees, where that differs from the stored value. Falls back to the value. */
    private String label;

    /** Lowest first. Grades and seniority rarely sort alphabetically into anything meaningful. */
    private Integer displayOrder = 0;

    /**
     * Retired rather than deleted.
     *
     * <p>An inactive value is refused for new entry and still renders on every record that already
     * holds it. Deleting it would leave history pointing at something the system can no longer
     * explain, which is the opposite of what a controlled list is for.
     */
    private Boolean isActive = true;

    /**
     * The value this one sits beneath, for lists that nest.
     *
     * <p>Only {@link ReferenceListType#DEPARTMENT} uses it today: IDC's structure is
     * IDC → division → sub-unit, and {@code Department} has no parent field at all, so the 14
     * sub-units in the TalentLink export had nowhere to go.
     */
    private String parentId;

    /** Where this value came from — "TalentLink export 2026-12-18", "existing tenant data". */
    private String source;

    private LocalDateTime createdAt;

    private LocalDateTime updatedAt;

    public ReferenceValue() {
        this.createdAt = LocalDateTime.now();
        this.updatedAt = LocalDateTime.now();
    }

    public ReferenceValue(ReferenceListType listType, String value, String label, int displayOrder) {
        this();
        this.listType = listType;
        this.value = value;
        this.label = label;
        this.displayOrder = displayOrder;
    }

    protected void onUpdate() {
        this.updatedAt = LocalDateTime.now();
    }

    /** What to show: the label where one was given, otherwise the stored value. */
    public String displayLabel() {
        return label == null || label.isBlank() ? value : label;
    }

    public String getId() { return id; }
    public void setId(String id) { this.id = id; }

    public ReferenceListType getListType() { return listType; }
    public void setListType(ReferenceListType listType) { this.listType = listType; }

    public String getValue() { return value; }
    public void setValue(String value) { this.value = value; }

    public String getLabel() { return label; }
    public void setLabel(String label) { this.label = label; }

    public Integer getDisplayOrder() { return displayOrder; }
    public void setDisplayOrder(Integer displayOrder) { this.displayOrder = displayOrder; }

    public Boolean getIsActive() { return isActive; }
    public void setIsActive(Boolean isActive) { this.isActive = isActive; }

    public String getParentId() { return parentId; }
    public void setParentId(String parentId) { this.parentId = parentId; }

    public String getSource() { return source; }
    public void setSource(String source) { this.source = source; }

    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }

    public LocalDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(LocalDateTime updatedAt) { this.updatedAt = updatedAt; }
}
