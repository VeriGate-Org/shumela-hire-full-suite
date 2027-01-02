/**
 * Pure logic for the contract clause editor — clause list manipulation and a client-side
 * evaluation of the one real conditional clause (ASR_CLAUSE) this feature has. Extracted here
 * rather than left inline in the editor component, same convention
 * `admin/email-templates/library.ts` uses for its own pure derivations.
 *
 * Simpler than the email-template library: one flat clause shape, not four clause types, and no
 * "subject coverage" concept to validate (there is no SUBJECT clause here at all).
 */

import { ASR_CLAUSE_CONDITION_KEY, ContractClause } from '@/types/contractTemplate';

/** A fresh, blank clause — the admin fills in clauseNumber/heading/bodyTemplate themselves,
 *  since none of those can be guessed. */
export function newClause(sortOrder: number): ContractClause {
  return {
    clauseNumber: '',
    heading: null,
    bodyTemplate: '',
    sortOrder,
    conditional: false,
    conditionKey: null,
  };
}

/** Renumbers sortOrder to match array position — the only thing that determines render order.
 *  `clauseNumber` is untouched: renumbering it automatically would silently renumber a clause a
 *  lawyer may already cite elsewhere by its number. */
export function renumber(clauses: ContractClause[]): ContractClause[] {
  return clauses.map((c, i) => ({ ...c, sortOrder: i }));
}

export function addClause(clauses: ContractClause[]): ContractClause[] {
  return [...clauses, newClause(clauses.length)];
}

export function removeClauseAt(clauses: ContractClause[], index: number): ContractClause[] {
  return renumber(clauses.filter((_, i) => i !== index));
}

export function updateClauseAt(
  clauses: ContractClause[],
  index: number,
  patch: Partial<ContractClause>,
): ContractClause[] {
  return clauses.map((c, i) => (i === index ? { ...c, ...patch } : c));
}

/** Swaps this clause with its neighbour in the given direction. A no-op at either end. */
export function moveClause(clauses: ContractClause[], index: number, direction: -1 | 1): ContractClause[] {
  const target = index + direction;
  if (target < 0 || target >= clauses.length) return clauses;
  const copy = [...clauses];
  [copy[index], copy[target]] = [copy[target], copy[index]];
  return renumber(copy);
}

/** Clone for loading a past revision's clauses into the editor as the start of a new draft —
 *  edits must never mutate the history row they were opened from. */
export function cloneClauses(clauses: ContractClause[]): ContractClause[] {
  return clauses.map((c) => ({ ...c }));
}

export interface AsrClauseEvaluation {
  /** Whether any clause in this draft is conditioned on ASR_CLAUSE at all. */
  hasAsrClause: boolean;
  /** Whether it will actually render, given the selected offer. Meaningless if hasAsrClause is
   *  false. */
  included: boolean;
  reason: string;
}

/**
 * Client-side mirror of `ContractDocumentService.clauseApplies` for the one real condition key
 * this feature has — computed from the draft's clauses plus the selected real offer's
 * `asrClauseApplicable` flag, so the editor can show "this clause will/won't render, because…"
 * without needing a backend evaluate endpoint (unlike EmailTemplate, which needed one because it
 * has many condition keys across 22 kinds; this one has exactly one).
 */
export function describeAsrClause(clauses: ContractClause[], asrClauseApplicable: boolean): AsrClauseEvaluation {
  const hasAsrClause = clauses.some((c) => c.conditional && c.conditionKey === ASR_CLAUSE_CONDITION_KEY);
  if (!hasAsrClause) {
    return { hasAsrClause: false, included: false, reason: 'No clause in this draft is conditioned on ASR_CLAUSE' };
  }
  return asrClauseApplicable
    ? { hasAsrClause: true, included: true, reason: 'Included — the selected offer has the ASR clause applicable' }
    : { hasAsrClause: true, included: false, reason: 'Omitted — the selected offer does not have the ASR clause applicable' };
}
