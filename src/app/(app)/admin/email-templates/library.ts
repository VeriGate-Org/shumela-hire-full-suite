/**
 * Pure logic for the email template editor — clause list manipulation, the client-side mirror of
 * the backend's activate-time subject-coverage rule, and the preview screen's sample field map.
 * Extracted here rather than left inline in the editor component, same convention job-templates'
 * `library.ts` uses for its own pure derivations.
 */

import {
  EMAIL_TEMPLATE_FIELDS,
  EMAIL_TEMPLATE_SAMPLE_VALUES,
  EmailClause,
  EmailClauseType,
  EmailTemplateKind,
} from '@/types/emailTemplate';

/** A fresh clause of the given type, with the defaults each clause type needs to render as
 *  something rather than nothing the moment it's added. */
export function newClause(clauseType: EmailClauseType, sortOrder: number): EmailClause {
  return {
    clauseType,
    heading: null,
    bodyTemplate: clauseType === 'CTA_BUTTON' ? 'Click here' : '',
    linkTemplate: clauseType === 'CTA_BUTTON' ? '' : null,
    rows: [],
    sortOrder,
    conditional: false,
    conditionKey: null,
  };
}

/** Renumbers sortOrder to match array position — the only thing that actually determines render
 *  order, so every mutation below restores it rather than leaving stale gaps or duplicates. */
export function renumber(clauses: EmailClause[]): EmailClause[] {
  return clauses.map((c, i) => ({ ...c, sortOrder: i }));
}

export function addClause(clauses: EmailClause[], clauseType: EmailClauseType): EmailClause[] {
  return [...clauses, newClause(clauseType, clauses.length)];
}

export function removeClauseAt(clauses: EmailClause[], index: number): EmailClause[] {
  return renumber(clauses.filter((_, i) => i !== index));
}

export function updateClauseAt(
  clauses: EmailClause[],
  index: number,
  patch: Partial<EmailClause>,
): EmailClause[] {
  return clauses.map((c, i) => (i === index ? { ...c, ...patch } : c));
}

/** Swaps this clause with its neighbour in the given direction. A no-op at either end, rather
 *  than wrapping around or throwing. */
export function moveClause(clauses: EmailClause[], index: number, direction: -1 | 1): EmailClause[] {
  const target = index + direction;
  if (target < 0 || target >= clauses.length) return clauses;
  const copy = [...clauses];
  [copy[index], copy[target]] = [copy[target], copy[index]];
  return renumber(copy);
}

/** Deep-enough clone for loading a past revision's clauses into the editor as the start of a new
 *  draft — edits must never mutate the history row they were opened from. */
export function cloneClauses(clauses: EmailClause[]): EmailClause[] {
  return clauses.map((c) => ({ ...c, rows: c.rows.map((r) => ({ ...r })) }));
}

/**
 * The client-side mirror of `EmailTemplateController.validateSubjectCoverage` — same three
 * checks, same wording, so the editor can reject before a save round-trip rather than only after
 * clicking Activate. The server still re-checks at activate time; this is a faster no for the
 * admin, not a replacement for it.
 */
export function validateSubjectCoverage(clauses: EmailClause[]): string | null {
  const subjectClauses = clauses.filter((c) => c.clauseType === 'SUBJECT');

  if (subjectClauses.length === 0) {
    return 'This template has no subject clause — every email needs one';
  }

  const defaultCount = subjectClauses.filter((c) => !c.conditional).length;
  if (defaultCount === 0) {
    return 'This template has no default (non-conditional) subject clause — a status with no '
      + 'matching clause would send with an empty subject';
  }
  if (defaultCount > 1) {
    return 'This template has more than one default subject clause — exactly one must be '
      + 'non-conditional';
  }

  const seenConditionKeys = new Set<string>();
  for (const clause of subjectClauses) {
    if (!clause.conditional) continue;
    if (!clause.conditionKey || !clause.conditionKey.trim()) {
      return 'A conditional subject clause is missing its condition key';
    }
    if (seenConditionKeys.has(clause.conditionKey)) {
      return `Two subject clauses both claim condition key '${clause.conditionKey}' — only one `
        + 'can win, and which one is not guaranteed';
    }
    seenConditionKeys.add(clause.conditionKey);
  }
  return null;
}

/** The List screen's one-line summary of what a kind's clauses actually do — only calling out
 *  what varies (conditional branching, details boxes, CTA buttons), since every kind has at
 *  least one plain paragraph and that alone says nothing. */
export function summarizeClauses(clauses: EmailClause[]): string {
  const parts: string[] = [];

  const conditionalSubjects = clauses.filter((c) => c.clauseType === 'SUBJECT' && c.conditional).length;
  if (conditionalSubjects > 1) parts.push(`${conditionalSubjects} conditional subjects`);

  const conditionalBodies = clauses.filter((c) => c.clauseType !== 'SUBJECT' && c.conditional).length;
  if (conditionalBodies > 1) parts.push(`${conditionalBodies} conditional bodies`);

  const detailsBoxes = clauses.filter((c) => c.clauseType === 'DETAILS_BOX').length;
  if (detailsBoxes > 0) parts.push(`${detailsBoxes} details box${detailsBoxes === 1 ? '' : 'es'}`);

  const ctaButtons = clauses.filter((c) => c.clauseType === 'CTA_BUTTON').length;
  if (ctaButtons > 0) parts.push(`${ctaButtons} CTA button${ctaButtons === 1 ? '' : 's'}`);

  return parts.join(' · ');
}

/** Sample data for this kind's preview, built from the real fields its default template uses
 *  (register #141's classpath JSON, not a guess) so a preview with no real record picked never
 *  ships an unresolved {{token}}. */
export function buildSampleFields(kind: EmailTemplateKind): Record<string, string> {
  const fields: Record<string, string> = {};
  for (const key of EMAIL_TEMPLATE_FIELDS[kind] ?? []) {
    fields[key] = EMAIL_TEMPLATE_SAMPLE_VALUES[key] ?? `{{${key}}}`;
  }
  return fields;
}
