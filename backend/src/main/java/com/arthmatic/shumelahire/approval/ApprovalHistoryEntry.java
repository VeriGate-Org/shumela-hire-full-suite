package com.arthmatic.shumelahire.approval;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * One approval decision that has been taken, seen from the viewer's side.
 *
 * @param decidedBy the decider's name on an item the viewer raised; null when nobody is recorded
 * @param raisedBy  the raiser's name on an item the viewer decided
 * @param stage     the requisition stage decided, HR_MANAGER or EXECUTIVE; null elsewhere
 * @param reason    why it was rejected or returned; null on an approval
 */
public record ApprovalHistoryEntry(
        String id,
        PendingApproval.Kind kind,
        String title,
        String subtitle,
        Relation relation,
        Outcome outcome,
        LocalDateTime decidedAt,
        String decidedBy,
        String raisedBy,
        String stage,
        BigDecimal stakeAmount,
        String stakeLabel,
        String reason) {

    /** The viewer's part in it. */
    public enum Relation { DECIDED, RAISED }

    public enum Outcome { APPROVED, REJECTED, RETURNED }
}
