package com.arthmatic.shumelahire.entity;

/**
 * The fixed, sequential sign-off chain on a requisition's preferred candidate — register #122,
 * mirroring the real IDC appointment memo's sign-off block (RECOMMENDED BY / SUPPORTED BY /
 * APPROVED BY). Deliberately fixed and sequential, no delegation/escalation complexity — the
 * same simplification the requisition's own approval chain already settled on (see
 * {@code DelegationMatrixService}'s own note on the band-ceiling escalation being removed).
 */
public enum SignOffStage {
    /** The hiring manager's own recommendation — a distinct, accountable signature on the final
     *  memo, not automatically satisfied by whoever clicked "mark as preferred". */
    RECOMMENDED_BY,
    /** HR's support — the same role that already owns the requisition's own HR-approval stage. */
    SUPPORTED_BY,
    /** The Executive's final sign-off. */
    APPROVED_BY;

    public User.Role requiredRole() {
        return switch (this) {
            case RECOMMENDED_BY -> User.Role.HIRING_MANAGER;
            case SUPPORTED_BY -> User.Role.HR_MANAGER;
            case APPROVED_BY -> User.Role.EXECUTIVE;
        };
    }

    public SignOffStage next() {
        return switch (this) {
            case RECOMMENDED_BY -> SUPPORTED_BY;
            case SUPPORTED_BY -> APPROVED_BY;
            case APPROVED_BY -> null;
        };
    }

    public static SignOffStage first() {
        return RECOMMENDED_BY;
    }
}
