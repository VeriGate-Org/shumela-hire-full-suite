'use client';

import React, { useCallback, useEffect, useState } from 'react';
import FilterChips from '@/components/record/FilterChips';
import { apiFetch } from '@/lib/api-fetch';
import {
  ApprovalHistoryEntry,
  ApprovalHistoryResult,
  HistoryOutcome,
  HistoryRelation,
  OUTCOME_LABEL,
  decidedOn,
  historyLine,
  isApprovalHistoryResult,
} from './history';
import { KIND_LABEL, money, recordHref, unavailableNote } from './queue';

type HistoryFilter = 'all' | HistoryRelation;

const OUTCOME_CLASS: Record<HistoryOutcome, string> = {
  APPROVED: 'text-success',
  REJECTED: 'text-error',
  RETURNED: 'text-foreground',
};

/**
 * Decisions already taken: the viewer's own, and those others took on what the viewer raised.
 *
 * <p>Loads apart from the queue, so a slow or failed history never hides what is waiting.
 */
export default function HistoryPanel() {
  const [result, setResult] = useState<ApprovalHistoryResult | null>(null);
  const [loading, setLoading] = useState(true);
  const [filter, setFilter] = useState<HistoryFilter>('all');

  const load = useCallback(async () => {
    setLoading(true);
    try {
      const response = await apiFetch('/api/approvals/history');
      const payload = response.ok ? await response.json() : null;
      setResult(isApprovalHistoryResult(payload) ? payload : null);
    } catch {
      setResult(null);
    } finally {
      setLoading(false);
    }
  }, []);

  useEffect(() => {
    void load();
  }, [load]);

  const items = result?.items ?? [];
  const decided = result?.decidedTotal ?? 0;
  const raised = result?.raisedTotal ?? 0;
  const total = decided + raised;
  const shown = filter === 'all' ? items : items.filter((entry) => entry.relation === filter);
  const shownTotal = filter === 'DECIDED' ? decided : filter === 'RAISED' ? raised : total;
  const unavailable = Object.entries(result?.unavailableSources ?? {});

  return (
    <section aria-label="History" className="enterprise-card">
      <div className="flex items-baseline justify-between gap-3 px-5 py-4 border-b border-border flex-wrap">
        <h2 className="text-[0.8125rem] font-extrabold tracking-[-0.01em] text-foreground">History</h2>
        <span className="text-xs text-muted-foreground">
          {loading
            ? 'Loading…'
            : !result
              ? 'Not available'
              : shown.length < shownTotal
                ? `Latest ${shown.length} of ${shownTotal}`
                : shownTotal > 0
                  ? `${shownTotal} decided`
                  : 'Nothing yet'}
        </span>
      </div>

      {/* Only worth offering when there are both kinds to tell apart. A Recruiter only has one. */}
      {decided > 0 && raised > 0 && (
        <FilterChips
          aria-label="Filter history"
          chips={[
            { key: 'all', label: 'All', count: total },
            { key: 'DECIDED', label: 'Decided by you', count: decided },
            { key: 'RAISED', label: 'Raised by you', count: raised },
          ]}
          activeKey={filter}
          onChange={(key) => setFilter(key as HistoryFilter)}
        />
      )}

      {unavailable.length > 0 && (
        <ul className="px-5 pt-4 space-y-1">
          {unavailable.map(([source, reason]) => (
            <li key={source} className="text-xs text-muted-foreground">
              {unavailableNote(source, reason)}
            </li>
          ))}
        </ul>
      )}

      {shown.length > 0 ? (
        <ul>
          {shown.map((entry, index) => (
            <HistoryRow key={`${entry.relation}-${entry.kind}-${entry.id}-${index}`} entry={entry} />
          ))}
        </ul>
      ) : (
        <div className="px-5 py-6 text-sm text-muted-foreground">
          {loading ? (
            'Loading…'
          ) : result ? (
            unavailable.length > 0
              ? 'Nothing found in the sources that could be read.'
              : 'Nothing you raised or decided has a decision yet.'
          ) : (
            <>
              The history could not be read.{' '}
              <button type="button" onClick={() => void load()} className="font-bold text-primary underline">
                Try again
              </button>
            </>
          )}
        </div>
      )}
    </section>
  );
}

function HistoryRow({ entry }: { entry: ApprovalHistoryEntry }) {
  const href = recordHref(entry);
  const body = (
    <div className="flex items-start justify-between gap-4 flex-wrap">
      <div className="min-w-0 flex-1">
        <div className="font-bold text-sm text-foreground truncate">{entry.title || 'Not titled'}</div>
        <div className="text-xs text-muted-foreground truncate">
          {entry.subtitle ? `${entry.subtitle} · ` : ''}
          {historyLine(entry)}
        </div>
        {entry.reason && (
          <div className="mt-1 text-xs text-muted-foreground break-words">Reason: {entry.reason}</div>
        )}
      </div>

      <div className="shrink-0 text-right">
        <div className="text-[0.5625rem] font-extrabold uppercase tracking-[0.14em] text-muted-foreground">
          {KIND_LABEL[entry.kind] ?? entry.kind}
        </div>
        <div className="text-sm font-bold text-foreground tabular-nums mt-0.5">
          {money(entry.stakeAmount) ?? 'No amount'}
        </div>
        {entry.stakeLabel && <div className="text-xs text-muted-foreground">{entry.stakeLabel}</div>}
      </div>

      <div className="shrink-0 text-right min-w-[7rem]">
        <div className={`text-sm font-bold ${OUTCOME_CLASS[entry.outcome] ?? 'text-foreground'}`}>
          {OUTCOME_LABEL[entry.outcome] ?? entry.outcome}
        </div>
        <div className="text-xs text-muted-foreground tabular-nums mt-0.5">{decidedOn(entry.decidedAt)}</div>
      </div>
    </div>
  );

  return (
    <li className="border-t border-border first:border-t-0">
      {href ? (
        <a
          href={href}
          className="block px-5 py-3.5 hover:bg-muted focus-visible:outline-2 focus-visible:outline-primary transition-colors"
        >
          {body}
        </a>
      ) : (
        <div className="px-5 py-3.5">{body}</div>
      )}
    </li>
  );
}
