'use client';

import React, { useEffect, useState } from 'react';
import Link from 'next/link';
import { useRouter } from 'next/navigation';
import { apiFetch } from '@/lib/api-fetch';
import DecisionBar, { PrimaryAction, SecondaryAction } from '@/components/record/DecisionBar';

/**
 * The parts every role's dashboard is built from.
 *
 * <p>The one rule they share: a figure that could not be read says so. It never becomes a zero, and
 * "nothing is waiting on you" is only ever said when every source answered.
 */

/** Undefined while loading, null when it could not be read. */
export type Reading<T> = T | null | undefined;

/** Props the page hands to every role dashboard. */
export interface RoleDashboardViewProps {
  /** The role being viewed, as the switcher names it. */
  roleLabel?: string;
  /** Handed down by the page, because the dashboard owns the band. */
  actions?: React.ReactNode;
}

async function read<T>(path: string, pick: (body: any) => T | null | undefined): Promise<T | null> {
  try {
    const response = await apiFetch(path);
    if (!response.ok) return null;
    return pick(await response.json()) ?? null;
  } catch {
    return null;
  }
}

/**
 * Reads one endpoint. Pass a null path when the figure does not apply, and nothing is requested.
 * `pick` is applied once per path, so it may be written inline; return null for a body that does
 * not hold the figure.
 */
export function useReading<T>(path: string | null, pick: (body: any) => T | null | undefined): Reading<T> {
  const [state, setState] = useState<{ path: string | null; value: Reading<T> }>({ path: null, value: undefined });
  useEffect(() => {
    if (!path) return undefined;
    let cancelled = false;
    void read(path, pick).then((value) => {
      if (!cancelled) setState({ path, value });
    });
    return () => {
      cancelled = true;
    };
    // pick is deliberately left out: it is usually an inline function, and would refetch every render.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [path]);
  return state.path === path ? state.value : undefined;
}

export const listOf = <T,>(body: any): T[] | null =>
  Array.isArray(body) ? body : Array.isArray(body?.content) ? body.content : null;

export const numberAt = (key: string) => (body: any): number | null =>
  typeof body?.[key] === 'number' ? body[key] : null;

export const totalOf = (body: any): number | null => {
  const total = body?.totalElements ?? body?.page?.totalElements;
  return typeof total === 'number' ? total : null;
};

/** Applies a derivation to a reading, leaving "loading" and "unavailable" as they are. */
export function derive<T, R>(reading: Reading<T>, fn: (value: T) => R): Reading<R> {
  return reading === undefined ? undefined : reading === null ? null : fn(reading);
}

export const plural = (count: number, one: string, many = `${one}s`) => (count === 1 ? one : many);

/** A candidate's name off an application or an interview's application, whichever field carries it. */
export function candidateNameOf(application: any): string {
  const applicant = application?.applicant;
  const full = [applicant?.name, applicant?.surname].filter(Boolean).join(' ').trim();
  return full || application?.candidateName || application?.applicantName || '';
}

export function shortDate(iso?: string | null): string {
  const date = iso ? new Date(iso) : null;
  if (!date || Number.isNaN(date.getTime())) return 'Date not recorded';
  return date.toLocaleDateString('en-ZA', { day: 'numeric', month: 'short', year: 'numeric' });
}

/** "Today, 10:00", "Tomorrow, 14:30" or "Mon, 28 Dec, 09:00". */
export function whenLabel(iso?: string | null, now: Date = new Date()): string {
  const date = iso ? new Date(iso) : null;
  if (!date || Number.isNaN(date.getTime())) return 'Time not set';
  const time = date.toLocaleTimeString('en-ZA', { hour: '2-digit', minute: '2-digit' });
  const tomorrow = new Date(now);
  tomorrow.setDate(tomorrow.getDate() + 1);
  if (date.toDateString() === now.toDateString()) return `Today, ${time}`;
  if (date.toDateString() === tomorrow.toDateString()) return `Tomorrow, ${time}`;
  return `${date.toLocaleDateString('en-ZA', { weekday: 'short', day: 'numeric', month: 'short' })}, ${time}`;
}

export interface CountCardProps {
  title: string;
  count: Reading<number>;
  /** Follows the figure: "in the next 7 days". */
  label: string;
  /** One more fact worth knowing, shown under the figure. */
  note?: string | null;
  href?: string;
  action?: string;
  tone?: 'default' | 'attention';
}

export function CountCard({ title, count, label, note, href, action, tone = 'default' }: CountCardProps) {
  const alert = tone === 'attention' && typeof count === 'number' && count > 0;
  return (
    <section aria-label={title} className="enterprise-card p-5 flex flex-col gap-3">
      <h2 className="text-[0.8125rem] font-extrabold text-foreground">{title}</h2>
      <div>
        <p className="text-sm text-muted-foreground">
          {count === undefined ? (
            'Loading…'
          ) : count === null ? (
            'Count unavailable'
          ) : (
            <>
              <b className={`text-2xl font-extrabold tabular-nums ${alert ? 'text-error-on-tint' : 'text-foreground'}`}>
                {count}
              </b>{' '}
              {label}
            </>
          )}
        </p>
        {note && <p className="mt-1 text-xs text-muted-foreground">{note}</p>}
      </div>
      {href && action && (
        <Link href={href} className="mt-auto text-xs font-semibold text-primary hover:underline">
          {action}
        </Link>
      )}
    </section>
  );
}

export function CardGrid({ children }: { children: React.ReactNode }) {
  // Four cards sit in one row on a wide screen instead of leaving the last one alone on a second.
  const columns = React.Children.toArray(children).length === 4 ? 'xl:grid-cols-4' : 'lg:grid-cols-3';
  return <div className={`grid grid-cols-1 sm:grid-cols-2 ${columns} gap-4`}>{children}</div>;
}

export function PanelGrid({ children }: { children: React.ReactNode }) {
  return <div className="grid grid-cols-1 lg:grid-cols-2 gap-4 items-start">{children}</div>;
}

export interface ListRow {
  id: string;
  primary: string;
  secondary?: string;
  badge?: string;
  href?: string | null;
  /** A labelled button-like link at the end of the row, when the row has one obvious next step. */
  action?: { label: string; href: string };
}

export interface ListCardProps {
  title: string;
  note?: string;
  rows: Reading<ListRow[]>;
  /** What to say when there are none. */
  empty: string;
  /** Rows beyond this are counted, not listed. */
  limit?: number;
  href?: string;
  action?: string;
}

export function ListCard({ title, note, rows, empty, limit = 5, href, action }: ListCardProps) {
  const message = rows === undefined ? 'Loading…' : rows === null ? 'This list could not be loaded.' : rows.length === 0 ? empty : null;
  const hidden = rows ? rows.length - limit : 0;
  return (
    <section aria-label={title} className="enterprise-card min-w-0">
      <div className="flex items-baseline justify-between gap-3 px-5 py-4 border-b border-border flex-wrap">
        <h2 className="text-[0.8125rem] font-extrabold tracking-[-0.01em] text-foreground">{title}</h2>
        {note && <span className="text-xs text-muted-foreground">{note}</span>}
      </div>
      <div className="px-5 py-3">
        {message ? (
          <p className="text-sm text-muted-foreground py-2">{message}</p>
        ) : (
          <ul>
            {(rows ?? []).slice(0, limit).map((row) => (
              <li
                key={row.id}
                className="flex items-center justify-between gap-3 py-2.5 border-t border-border first:border-t-0"
              >
                <div className="min-w-0">
                  {row.href ? (
                    <Link href={row.href} className="block font-bold text-sm text-foreground truncate hover:underline">
                      {row.primary}
                    </Link>
                  ) : (
                    <p className="font-bold text-sm text-foreground truncate">{row.primary}</p>
                  )}
                  {row.secondary && <p className="text-xs text-muted-foreground truncate">{row.secondary}</p>}
                </div>
                <div className="shrink-0 flex items-center gap-2">
                  {row.badge && (
                    <span className="inline-flex items-center px-2 py-0.5 rounded-full text-[0.625rem] font-bold bg-muted text-muted-foreground">
                      {row.badge}
                    </span>
                  )}
                  {row.action && (
                    <Link
                      href={row.action.href}
                      className="rounded-full border border-border px-3 py-1 text-xs font-semibold text-foreground hover:bg-accent"
                    >
                      {row.action.label}
                    </Link>
                  )}
                </div>
              </li>
            ))}
          </ul>
        )}
        {(hidden > 0 || (href && action)) && (
          <div className="flex items-center justify-between gap-3 pt-2 pb-1">
            {href && action ? (
              <Link href={href} className="text-xs font-semibold text-primary hover:underline">
                {action}
              </Link>
            ) : (
              <span />
            )}
            {hidden > 0 && <span className="text-xs text-muted-foreground">and {hidden} more</span>}
          </div>
        )}
      </div>
    </section>
  );
}

export interface QuickLink {
  label: string;
  href: string;
}

export function QuickLinks({ title = 'Go to', links }: { title?: string; links: QuickLink[] }) {
  if (links.length === 0) return null;
  return (
    <nav aria-label={title} className="enterprise-card p-5">
      <h2 className="text-[0.8125rem] font-extrabold text-foreground">{title}</h2>
      <div className="mt-3 flex flex-wrap gap-2">
        {links.map((link) => (
          <Link
            key={link.href}
            href={link.href}
            className="rounded-full border border-border px-4 py-2 text-[0.8125rem] font-semibold text-foreground transition-colors hover:bg-accent"
          >
            {link.label}
          </Link>
        ))}
      </div>
    </nav>
  );
}

export interface Duty {
  count: Reading<number>;
  /** Completes "1 …" and "3 …": "approval is waiting on you" / "approvals are waiting on you". */
  one: string;
  many: string;
  /** Names the source when it could not be read: "Approvals". */
  source: string;
  action: string;
  href: string;
}

/** What this person has to do next, most important first, or a plain statement that there is nothing. */
export function DutyDecisionBar({ duties, settled }: { duties: Duty[]; settled: string }) {
  const router = useRouter();
  if (duties.some((duty) => duty.count === undefined)) return null;

  const owed = duties.filter((duty) => (duty.count ?? 0) > 0);
  const unread = [...new Set(duties.filter((duty) => duty.count === null).map((duty) => duty.source))];
  const unreadNote = unread.length > 0 ? `Could not be checked: ${unread.join(', ')}.` : '';
  const say = (duty: Duty) => `${duty.count} ${duty.count === 1 ? duty.one : duty.many}`;

  if (owed.length === 0) {
    return unread.length > 0 ? (
      <DecisionBar ask="We could not check everything that may be waiting on you." why={unreadNote} tone="stopped" />
    ) : (
      <DecisionBar ask="Nothing is waiting on you." why={settled} tone="settled" />
    );
  }

  const [first, ...rest] = owed;
  const why = [rest.length > 0 ? `Also: ${rest.map(say).join(' · ')}.` : '', unreadNote].filter(Boolean).join(' ');
  return (
    <DecisionBar ask={`${say(first)}.`} why={why || undefined} tone="owed">
      <PrimaryAction onClick={() => router.push(first.href)}>{first.action}</PrimaryAction>
      {rest[0] && <SecondaryAction onClick={() => router.push(rest[0].href)}>{rest[0].action}</SecondaryAction>}
    </DecisionBar>
  );
}
