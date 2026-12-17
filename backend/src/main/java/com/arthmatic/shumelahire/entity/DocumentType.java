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
    ID_DOCUMENT
}