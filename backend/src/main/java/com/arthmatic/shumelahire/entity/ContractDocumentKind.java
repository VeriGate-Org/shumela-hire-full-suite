package com.arthmatic.shumelahire.entity;

/**
 * Which of the four real IDC document shapes a {@link ContractTemplate} revision is for.
 *
 * <p>Four, not five — {@code Permanent service contract.docx} and {@code Permanent service
 * contract (effective October 2026).docx} were confirmed, by diffing both files, to be one
 * template with one placeholder-filled instance, not two template variants.
 */
public enum ContractDocumentKind {
    FTC_CONTRACT,
    FTC_APPOINTMENT_LETTER,
    PERMANENT_CONTRACT,
    PERMANENT_APPOINTMENT_LETTER
}
