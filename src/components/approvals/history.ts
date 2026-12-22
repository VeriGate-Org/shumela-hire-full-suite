/**
 * What a person has decided and what became of what they raised, as
 * {@code GET /api/approvals/history} returns it.
 */
import { serverDate } from '@/lib/serverTime';
import type { ApprovalKind } from './queue';

export type HistoryRelation = 'DECIDED' | 'RAISED';
export type HistoryOutcome = 'APPROVED' | 'REJECTED' | 'RETURNED';

export interface ApprovalHistoryEntry {
  id: string;
  kind: ApprovalKind;
  title?: string | null;
  subtitle?: string | null;
  relation: HistoryRelation;
  outcome: HistoryOutcome;
  decidedAt?: string | null;
  decidedBy?: string | null;
  raisedBy?: string | null;
  stage?: string | null;
  stakeAmount?: number | null;
  stakeLabel?: string | null;
  reason?: string | null;
}

export interface ApprovalHistoryResult {
  items: ApprovalHistoryEntry[];
  /** Whole-history counts. They exceed the number of items when older entries were left out. */
  decidedTotal: number;
  raisedTotal: number;
  unavailableSources: Record<string, string>;
}

export function isApprovalHistoryResult(value: unknown): value is ApprovalHistoryResult {
  if (typeof value !== 'object' || value === null) return false;
  const candidate = value as Partial<ApprovalHistoryResult>;
  return (
    Array.isArray(candidate.items) &&
    typeof candidate.decidedTotal === 'number' &&
    typeof candidate.raisedTotal === 'number'
  );
}

export const OUTCOME_LABEL: Record<HistoryOutcome, string> = {
  APPROVED: 'Approved',
  REJECTED: 'Rejected',
  RETURNED: 'Returned',
};

const STAGE_LABEL: Record<string, string> = {
  HR_MANAGER: 'HR stage',
  EXECUTIVE: 'executive stage',
};

/** Who did what: "Approved by you, HR stage · raised by Priya Naidoo", "Approved by Sipho Dlamini". */
export function historyLine(entry: ApprovalHistoryEntry): string {
  const outcome = OUTCOME_LABEL[entry.outcome] ?? entry.outcome;
  if (entry.relation === 'RAISED') {
    return entry.decidedBy ? `${outcome} by ${entry.decidedBy}` : outcome;
  }
  const stage = entry.stage ? STAGE_LABEL[entry.stage] : undefined;
  return `${outcome} by you${stage ? `, ${stage}` : ''}${
    entry.raisedBy ? ` · raised by ${entry.raisedBy}` : ''
  }`;
}

/** The day a decision was taken, in South African time. */
export function decidedOn(iso?: string | null): string {
  const date = serverDate(iso);
  if (!date) return 'Date not recorded';
  return new Intl.DateTimeFormat('en-ZA', {
    day: 'numeric',
    month: 'short',
    year: 'numeric',
    timeZone: 'Africa/Johannesburg',
  }).format(date);
}
