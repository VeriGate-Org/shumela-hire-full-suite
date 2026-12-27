package com.arthmatic.shumelahire.entity;

/**
 * An action recorded against a sign-off stage — register #122. RECOMMEND/SUPPORT/APPROVE each
 * belong to exactly one {@link SignOffStage}; REJECT and REASSIGN (register #125) are valid at
 * any stage.
 */
public enum SignOffAction {
    RECOMMEND,
    SUPPORT,
    APPROVE,
    REJECT,
    REASSIGN;

    /** The stage this forward action belongs to, or null for REJECT/REASSIGN (valid at any stage). */
    public SignOffStage stage() {
        return switch (this) {
            case RECOMMEND -> SignOffStage.RECOMMENDED_BY;
            case SUPPORT -> SignOffStage.SUPPORTED_BY;
            case APPROVE -> SignOffStage.APPROVED_BY;
            case REJECT, REASSIGN -> null;
        };
    }
}
