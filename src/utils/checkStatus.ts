/**
 * Shared per-check-type status resolution — extracted from `BackgroundCheckPanel`, which already
 * read `resultsJson` correctly, so `VerificationStatusSummary` could use the same logic instead
 * of its own (wrong) row-level-only inference.
 */

export interface CheckStatusRow {
  /** JSON array of check-type codes this row covers, e.g. '["ID_VERIFICATION","CREDIT_CHECK"]'. */
  checkTypes: string;
  status: string;
  overallResult: string | null;
  /** JSON object keyed by check-type code, e.g. '{"ID_VERIFICATION":{"status":"CLEAR"}}'. */
  resultsJson?: string | null;
}

export type CheckTypeStatus = 'CLEAR' | 'IN_PROGRESS' | 'ADVERSE' | 'PENDING';

const IN_PROGRESS_STATUSES = ['INITIATED', 'PENDING_CONSENT', 'IN_PROGRESS', 'PARTIAL_RESULTS'];

/**
 * The status of one check type, across every row that requested it. A row can bundle several
 * types under one overall status — that status is only the fallback. When the provider has
 * already returned a per-type result in `resultsJson`, that result wins, so a type the provider
 * cleared shows as cleared even while sibling types on the same row are still pending.
 */
export function resolveCheckTypeStatus(checkType: string, checks: CheckStatusRow[]): CheckTypeStatus {
  for (const check of checks) {
    let types: string[] = [];
    try {
      types = JSON.parse(check.checkTypes || '[]');
    } catch {
      /* ignore malformed rows rather than let one bad record break the whole summary */
    }
    if (!types.includes(checkType)) continue;

    if (check.resultsJson) {
      try {
        const perType = JSON.parse(check.resultsJson) as Record<string, { status?: string } | undefined>;
        const status = perType[checkType]?.status;
        if (status === 'CLEAR') return 'CLEAR';
        if (status === 'ADVERSE') return 'ADVERSE';
      } catch {
        /* fall through to the row-level status below */
      }
    }

    if (check.status === 'COMPLETED' && check.overallResult === 'CLEAR') return 'CLEAR';
    if (check.overallResult === 'ADVERSE') return 'ADVERSE';
    if (IN_PROGRESS_STATUSES.includes(check.status)) return 'IN_PROGRESS';
  }
  return 'PENDING';
}

/** How many of `checkTypesList` are already CLEAR, across however many rows cover them. */
export function countClearCheckTypes(checkTypesList: string[], checks: CheckStatusRow[]): number {
  return checkTypesList.filter((ct) => resolveCheckTypeStatus(ct, checks) === 'CLEAR').length;
}
