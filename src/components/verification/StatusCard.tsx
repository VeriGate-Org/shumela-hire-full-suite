'use client';

import React from 'react';

export type StatusRowState = 'done' | 'wait' | 'idle' | 'blocked';

export interface StatusCardRow {
  key: string;
  label: string;
  state: StatusRowState;
  /** e.g. "Completed", "In progress — 22 Dec", "Not yet". */
  stateLabel: string;
}

export type BadgeTone = 'ok' | 'wait' | 'block';

interface StatusCardProps {
  icon: React.ReactNode;
  /** True when `icon` already carries its own brand background (e.g. a provider's logo mark) —
   * rendered as-is rather than inside the default teal/navy gradient tile, so the two
   * backgrounds don't stack. */
  iconIsBrandMark?: boolean;
  title: string;
  subtitle?: string;
  /** A small third line under the subtitle — e.g. a provider/compliance credit line. */
  meta?: string;
  badge?: { label: string; tone: BadgeTone };
  rows: StatusCardRow[];
  /** A short line surfacing the latest event (e.g. a webhook), shown under the rows. */
  footer?: { text: string; tone?: 'wait' | 'block' };
  /** Rendered in the header, e.g. a "Run check" / "Request" button. */
  action?: React.ReactNode;
  /** Shown instead of rows when there is nothing configured/requested yet. */
  emptyState?: React.ReactNode;
}

const BADGE_CLASSES: Record<BadgeTone, string> = {
  ok: 'bg-emerald-100 text-emerald-700 dark:bg-emerald-900/30 dark:text-emerald-400',
  wait: 'bg-amber-100 text-amber-700 dark:bg-amber-900/30 dark:text-amber-400',
  block: 'bg-red-100 text-red-700 dark:bg-red-900/30 dark:text-red-400',
};

const DOT_CLASSES: Record<StatusRowState, string> = {
  done: 'bg-emerald-500 text-white',
  wait: 'border-2 border-dashed border-muted-foreground bg-transparent',
  idle: 'border-2 border-border bg-transparent',
  blocked: 'bg-red-500 text-white',
};

const STATE_LABEL_CLASSES: Record<StatusRowState, string> = {
  done: 'text-emerald-600 dark:text-emerald-400',
  wait: 'text-amber-600 dark:text-amber-400',
  idle: 'text-muted-foreground',
  blocked: 'text-red-600 dark:text-red-400',
};

function Dot({ state }: { state: StatusRowState }) {
  return (
    <span className={`flex h-[18px] w-[18px] flex-shrink-0 items-center justify-center rounded-full text-[0.6rem] ${DOT_CLASSES[state]}`}>
      {state === 'done' && '✓'}
      {state === 'blocked' && '!'}
    </span>
  );
}

/**
 * One status card — Background Check, Delinquent Register, Psychometric Assessment all use this
 * same shape: a header with a completion badge, a row per thing being tracked, and an optional
 * footer surfacing the latest event. Matches the approved design
 * (verification-redesign-plan artifact).
 */
export default function StatusCard({ icon, iconIsBrandMark, title, subtitle, meta, badge, rows, footer, action, emptyState }: StatusCardProps) {
  return (
    <div className="enterprise-card p-4">
      <div className="flex items-center gap-3">
        <div
          className={
            iconIsBrandMark
              ? 'flex h-[34px] w-[34px] flex-shrink-0 items-center justify-center overflow-hidden rounded-[9px]'
              : 'flex h-[34px] w-[34px] flex-shrink-0 items-center justify-center rounded-[9px] bg-gradient-to-br from-primary to-[#032E49] text-gold-400'
          }
        >
          {icon}
        </div>
        <div className="min-w-0 flex-1">
          <p className="truncate text-sm font-extrabold tracking-[-0.01em] text-foreground">{title}</p>
          {subtitle && <p className="truncate text-xs text-muted-foreground">{subtitle}</p>}
          {meta && <p className="truncate text-[0.65rem] text-muted-foreground opacity-80">{meta}</p>}
        </div>
        {badge && (
          <span className={`flex-shrink-0 whitespace-nowrap rounded-full px-2.5 py-1 text-xs font-bold ${BADGE_CLASSES[badge.tone]}`}>
            {badge.label}
          </span>
        )}
      </div>

      {action && <div className="mt-3">{action}</div>}

      {emptyState ? (
        <div className="mt-3">{emptyState}</div>
      ) : (
        <div className="mt-3">
          {rows.map((row) => (
            <div key={row.key} className="flex items-center gap-2.5 border-t border-border py-2 first:border-t-0 first:pt-0">
              <Dot state={row.state} />
              <span className="min-w-0 flex-1 truncate text-sm text-foreground">{row.label}</span>
              <span className={`flex-shrink-0 text-xs font-semibold ${STATE_LABEL_CLASSES[row.state]}`}>{row.stateLabel}</span>
            </div>
          ))}
        </div>
      )}

      {footer && (
        <div
          className={`mt-3 flex items-center gap-1.5 rounded-lg px-2.5 py-2 text-xs font-semibold ${
            footer.tone === 'block'
              ? 'bg-red-100 text-red-700 dark:bg-red-900/30 dark:text-red-400'
              : 'bg-amber-100 text-amber-700 dark:bg-amber-900/30 dark:text-amber-400'
          }`}
        >
          <span aria-hidden="true">⚡</span>
          {footer.text}
        </div>
      )}
    </div>
  );
}
