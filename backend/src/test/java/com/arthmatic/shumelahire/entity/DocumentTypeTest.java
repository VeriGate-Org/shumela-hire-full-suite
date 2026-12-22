package com.arthmatic.shumelahire.entity;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Register #58: {@code DocumentType} had only {@code CV}/{@code SUPPORT}, so an applicant's ID
 * copy was indistinguishable in the data model from a qualification certificate or any other
 * non-CV attachment — the exact distinction IDC's delinquent-register near-miss needed could not
 * be represented. {@code ID_DOCUMENT} is additive: existing {@code SUPPORT} records are untouched.
 */
class DocumentTypeTest {

    private Document document(DocumentType type) {
        Document d = new Document();
        d.setType(type);
        return d;
    }

    @Test
    @DisplayName("isIdDocument is true only for ID_DOCUMENT")
    void isIdDocumentOnlyForIdDocumentType() {
        assertTrue(document(DocumentType.ID_DOCUMENT).isIdDocument());
        assertFalse(document(DocumentType.CV).isIdDocument());
        assertFalse(document(DocumentType.SUPPORT).isIdDocument());
    }

    @Test
    @DisplayName("An existing SUPPORT document is unaffected by the new value — not an ID document, still supporting")
    void existingSupportDocumentUnaffected() {
        Document support = document(DocumentType.SUPPORT);

        assertTrue(support.isSupporting());
        assertFalse(support.isIdDocument());
        assertFalse(support.isCv());
    }

    @Test
    @DisplayName("isSupporting is false for ID_DOCUMENT — the two are now distinct categories, not the same bucket")
    void idDocumentIsNotSupporting() {
        assertFalse(document(DocumentType.ID_DOCUMENT).isSupporting());
    }

    @Test
    @DisplayName("Register #54: isQualification is true only for QUALIFICATION, and does not leak into isSupporting")
    void isQualificationOnlyForQualificationType() {
        assertTrue(document(DocumentType.QUALIFICATION).isQualification());
        assertFalse(document(DocumentType.CV).isQualification());
        assertFalse(document(DocumentType.SUPPORT).isQualification());
        assertFalse(document(DocumentType.ID_DOCUMENT).isQualification());
        assertFalse(document(DocumentType.QUALIFICATION).isSupporting());
    }

    @Test
    @DisplayName("Register #55: isRightToWorkProof is true only for RIGHT_TO_WORK_PROOF, and is distinct from every other type")
    void isRightToWorkProofOnlyForRightToWorkProofType() {
        assertTrue(document(DocumentType.RIGHT_TO_WORK_PROOF).isRightToWorkProof());
        assertFalse(document(DocumentType.CV).isRightToWorkProof());
        assertFalse(document(DocumentType.SUPPORT).isRightToWorkProof());
        assertFalse(document(DocumentType.ID_DOCUMENT).isRightToWorkProof());
        assertFalse(document(DocumentType.QUALIFICATION).isRightToWorkProof());
        assertFalse(document(DocumentType.RIGHT_TO_WORK_PROOF).isSupporting());
        assertFalse(document(DocumentType.RIGHT_TO_WORK_PROOF).isQualification());
    }
}
