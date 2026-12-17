package com.arthmatic.shumelahire.entity;

/**
 * Where a requisition sits against its time-to-hire target — register item #40.
 *
 * <p>Deliberately four values, matching the register's own wording exactly. A requisition that
 * filled <em>within</em> target, or one that hasn't been approved yet, or one rejected after
 * approval, lands in none of these — the register names four buckets, not five, and this is
 * built to that literal spec rather than inventing a "closed on time" label it didn't ask for.</p>
 */
public enum RequisitionKpiBucket {
    ON_TRACK,
    ACTIVE_AND_MISSED,
    CLOSED_AFTER_MISSING,
    NO_KPI_APPLIED
}
