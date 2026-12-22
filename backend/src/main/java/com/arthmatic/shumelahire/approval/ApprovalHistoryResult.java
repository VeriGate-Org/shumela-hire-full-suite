package com.arthmatic.shumelahire.approval;

import java.util.List;
import java.util.Map;

/**
 * The viewer's approval history, newest first.
 *
 * @param items              the most recent entries, at most {@link ApprovalHistoryService#LIMIT}
 *                           of each relation
 * @param decidedTotal       everything the viewer decided, including entries past the limit
 * @param raisedTotal        everything the viewer raised that was decided, likewise
 * @param unavailableSources sources that failed, with the reason, so a short history is not read
 *                           as a complete one
 */
public record ApprovalHistoryResult(
        List<ApprovalHistoryEntry> items,
        int decidedTotal,
        int raisedTotal,
        Map<String, String> unavailableSources) {
}
