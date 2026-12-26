package com.arthmatic.shumelahire.entity;

/**
 * An action recorded against a sign-off stage — register #122. RECOMMEND/SUPPORT/APPROVE each
 * belong to exactly one {@link SignOffStage}; REJECT is valid at any stage.
 */
public enum SignOffAction {
    RECOMMEND,
    SUPPORT,
    APPROVE,
    REJECT;

    /** The stage this forward action belongs to, or null for REJECT (valid at any stage). */
    public SignOffStage stage() {
        return switch (this) {
            case RECOMMEND -> SignOffStage.RECOMMENDED_BY;
            case SUPPORT -> SignOffStage.SUPPORTED_BY;
            case APPROVE -> SignOffStage.APPROVED_BY;
            case REJECT -> null;
        };
    }
}
