'use client';

import React, { useEffect, useState } from 'react';
import Link from 'next/link';
import DistributionStrip, { Bucket } from '@/components/record/DistributionStrip';
import { requisitionService } from '@/services/requisitionService';
import { TimeToHireKpiBucketName, TimeToHireKpiSummary } from '@/types/workflow';

const BUCKET_ORDER: TimeToHireKpiBucketName[] = [
  'ON_TRACK',
  'ACTIVE_AND_MISSED',
  'CLOSED_AFTER_MISSING',
  'NO_KPI_APPLIED',
];

const BUCKET_LABELS: Record<TimeToHireKpiBucketName, string> = {
  ON_TRACK: 'On track',
  ACTIVE_AND_MISSED: 'Active, missed target',
  CLOSED_AFTER_MISSING: 'Closed after missing target',
  NO_KPI_APPLIED: 'No KPI applied',
};

const BUCKET_TONE: Record<TimeToHireKpiBucketName, Bucket['tone']> = {
  ON_TRACK: 'positive',
  ACTIVE_AND_MISSED: 'critical',
  CLOSED_AFTER_MISSING: 'warning',
  NO_KPI_APPLIED: 'default',
};

/**
 * The four-bucket time-to-hire dashboard — register item #40. Embedded as a section on the
 * requisitions queue page rather than a standalone route, so it's discoverable without a new nav
 * entry (a judgement call — the plan left placement open).
 *
 * <p>{@code unbucketed} is surfaced in the footnote rather than hidden: the register's own
 * four-bucket spec has no label for a requisition not yet approved, filled within target, or
 * rejected after approval — those requisitions genuinely belong in none of the four tiles.</p>
 */
export default function TimeToHireKpiDashboard({ mine = false }: { /** Only the caller's own requisitions. */ mine?: boolean }) {
  const [summary, setSummary] = useState<TimeToHireKpiSummary | null>(null);
  const [loading, setLoading] = useState(true);
  const [expanded, setExpanded] = useState<TimeToHireKpiBucketName | null>(null);

  useEffect(() => {
    // An answer to a filter since changed is dropped.
    let current = true;
    requisitionService
      .getKpiSummary(mine)
      .then((next) => { if (current) setSummary(next); })
      .catch(() => { if (current) setSummary(null); })
      .finally(() => { if (current) setLoading(false); });
    return () => { current = false; };
  }, [mine]);

  if (loading) {
    return null;
  }

  if (!summary) {
    return (
      <p className="mt-3.5 rounded-card border border-dashed border-border bg-card px-5 py-4 text-[0.8125rem] text-muted-foreground">
        Time-to-hire figures are unavailable — the summary did not respond.
      </p>
    );
  }

  const buckets: Bucket[] = BUCKET_ORDER.map((name) => ({
    label: BUCKET_LABELS[name],
    count: summary.countsByBucket[name] ?? 0,
    tone: BUCKET_TONE[name],
  }));

  const linkableBuckets = BUCKET_ORDER.filter((name) => name !== 'NO_KPI_APPLIED');

  return (
    <div className="mt-3.5">
      <DistributionStrip
        buckets={buckets}
        footnote={
          <>
            Time-to-hire — the clock starts at approval, not creation.{' '}
            {summary.unbucketed > 0 && (
              <>
                {summary.unbucketed} requisition{summary.unbucketed === 1 ? '' : 's'}{' '}
                {summary.unbucketed === 1 ? "isn't" : "aren't"} in any of these four tiles — not yet
                approved, filled within target, or rejected after approval.
              </>
            )}
          </>
        }
      />

      <div className="mt-3.5 grid grid-cols-1 gap-3.5 md:grid-cols-3">
        {linkableBuckets.map((name) => {
          const items = summary.itemsByBucket[name] ?? [];
          const isExpanded = expanded === name;
          return (
            <section
              key={name}
              className="overflow-hidden rounded-card border border-border bg-card shadow-[var(--shadow-sm)]"
            >
              <button
                type="button"
                onClick={() => setExpanded(isExpanded ? null : name)}
                aria-expanded={isExpanded}
                className="flex w-full items-center justify-between px-5 py-3.5 text-left"
              >
                <span className="text-[0.8125rem] font-extrabold tracking-[-0.01em] text-foreground">
                  {BUCKET_LABELS[name]}
                </span>
                <span className="text-[0.6875rem] text-muted-foreground">{items.length}</span>
              </button>
              {isExpanded && (
                <div className="border-t border-border">
                  {items.length === 0 ? (
                    <p className="px-5 py-4 text-[0.8125rem] text-muted-foreground">Nothing here.</p>
                  ) : (
                    <ul>
                      {items.map((item) => (
                        <li key={item.id} className="border-b border-border px-5 py-2.5 last:border-b-0">
                          <Link
                            href={`/requisitions/${item.id}`}
                            className="text-[0.8125rem] text-primary hover:underline"
                          >
                            {item.jobTitle}
                          </Link>
                          <p className="text-[0.6875rem] text-muted-foreground">
                            {item.department} ·{' '}
                            {item.workingDaysElapsed != null
                              ? `${item.workingDaysElapsed} of ${item.targetWorkingDays} working days`
                              : `target ${item.targetWorkingDays} working days`}
                          </p>
                        </li>
                      ))}
                    </ul>
                  )}
                </div>
              )}
            </section>
          );
        })}
      </div>
    </div>
  );
}
