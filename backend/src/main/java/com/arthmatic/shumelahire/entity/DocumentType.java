package com.arthmatic.shumelahire.entity;

public enum DocumentType {
    CV,
    SUPPORT,
    /**
     * The candidate's own ID document — register item #58. Split out of {@code SUPPORT} so a
     * document-visibility rule can someday say "this check type may only ever see the ID", which
     * is not expressible while an ID copy is indistinguishable from any other non-CV attachment.
     * Existing records never backfill into this value; they stay {@code SUPPORT}.
     */
    ID_DOCUMENT,
    /**
     * A qualification certificate or transcript uploaded at application stage — register item
     * #54. Split out of {@code SUPPORT} for the same reason {@code ID_DOCUMENT} was: without it,
     * a degree certificate is indistinguishable from any other attachment. Certificate vs.
     * transcript is not distinguished; one generic category, same precedent as {@code SUPPORT}.
     */
    QUALIFICATION,
    /**
     * Proof backing a declared right-to-work status other than South African citizenship — a
     * permanent residency permit, work visa, naturalisation certificate, or asylum permit.
     * Register item #55. One type covers all of them, the same precedent as {@code ID_DOCUMENT}
     * and {@code QUALIFICATION}: the specific document is identifiable by filename, and nothing
     * downstream presently needs to tell a work visa apart from a naturalisation certificate.
     */
    RIGHT_TO_WORK_PROOF
}