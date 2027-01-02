package com.arthmatic.shumelahire.entity;

/**
 * What an {@link EmailClause} renders as, mapped onto the existing
 * {@code EmailBrandKit} visual primitives rather than inventing new ones.
 *
 * <p>{@link #SUBJECT} is a clause type, not a separate field on {@link EmailTemplate}, because the
 * subject line varies conditionally too — see {@link EmailTemplateKind#APPLICATION_STATUS_CHANGED}.
 * Exactly one SUBJECT clause must resolve per render; {@link #PARAGRAPH}, {@link #DETAILS_BOX} and
 * {@link #CTA_BUTTON} clauses are each shown or hidden independently, zero to many at once.
 */
public enum EmailClauseType {
    SUBJECT,
    PARAGRAPH,
    DETAILS_BOX,
    CTA_BUTTON
}
