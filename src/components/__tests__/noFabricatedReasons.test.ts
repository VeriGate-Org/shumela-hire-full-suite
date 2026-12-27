import fs from 'fs';
import path from 'path';

/**
 * Register #126 — no screen may invent a reason on the user's behalf.
 *
 * <p>This is the only test in the register that addresses the *class* of defect rather than its
 * instances. Five destructive call sites independently decided what the user "must have meant":
 * offer reject sent the literal `'Rejected'`, shortlist removal sent
 * `'Removed from the shortlist'`, interview cancel defaulted a blank box to `'Cancelled'`, and the
 * job-posting detail page reached for `window.prompt`. Each was persisted, exported to the audit
 * trail, and in two cases emailed onward as somebody's stated decision.
 *
 * <p>Fixing five instances without guarding the pattern just waits for the sixth, so this fails on
 * a string literal being assigned to any of the reason fields in the files that end things.
 *
 * <p><b>Comments are stripped first</b>, deliberately. The fixes left explanatory comments quoting
 * the old literals verbatim — that is the point of them — and a tripwire that cannot tell a warning
 * from a recurrence would have to be either disabled or written around.
 */

const root = process.cwd();

/** Files that can end a candidacy, an offer, a posting or an interview. */
const DESTRUCTIVE_SOURCES = [
  'src/components/OfferSummaryPanel.tsx',
  'src/components/OfferManagement.tsx',
  'src/components/ShortlistButton.tsx',
  'src/components/ShortlistingPanel.tsx',
  'src/components/InterviewSummaryPanel.tsx',
  'src/components/JobPostingWorkflow.tsx',
  'src/app/(app)/applications/[id]/ClientPage.tsx',
  'src/app/(app)/applications/page.tsx',
  'src/app/(app)/pipeline/page.tsx',
  'src/app/(app)/job-postings/page.tsx',
  'src/app/(app)/job-postings/[id]/ClientPage.tsx',
  'src/app/(app)/candidate/applications/page.tsx',
  'src/app/(app)/candidate/offers/page.tsx',
];

/** The fields whose whole value is that a person wrote them. */
const REASON_KEYS = [
  'reason',
  'rejectionReason',
  'withdrawalReason',
  'withdrawnReason',
  'declineReason',
  'cancellationReason',
  'closureReason',
  'overrideReason',
  'postponementReason',
];

/**
 * Literals that are true statements rather than stand-ins.
 *
 * <p>`'Shortlisted from the candidate record'` describes *where the click happened*, on the
 * reversible direction of a toggle that asks for nothing. That is a fact about provenance, not a
 * judgement attributed to someone who never made one, and it should stay.
 */
const HONEST_LITERALS = ['Shortlisted from the candidate record'];

/** Block and line comments removed, so a comment quoting the old bug is not read as the bug. */
function withoutComments(source: string): string {
  return source
    .replace(/\/\*[\s\S]*?\*\//g, '')
    .replace(/(^|[^:])\/\/.*$/gm, '$1');
}

function offendingLines(source: string): string[] {
  const keys = REASON_KEYS.join('|');
  // `reason: 'text'` / `rejectionReason: "text"` — an object-literal assignment of a fixed string.
  //
  // The lookbehind matters: without it `score.overrideReason?.trim() ? score.overrideReason : 'no
  // reason recorded'` matched, because a ternary's colon looks exactly like a property colon. That
  // line is the honest opposite of this defect — it tells the reader nothing was recorded instead
  // of inventing something — so a tripwire that flags it would have been turned off within a week.
  const asProperty = new RegExp(`(?<![.\\w$])(${keys})\\s*:\\s*(['"\`])([^'"\`]*)\\2`, 'g');
  // `reason: next ? 'Added' : 'Removed'` — the shape ShortlistButton actually used, where both
  // branches are literals. Missed by the first version of this check.
  const asTernary = new RegExp(
    `(?<![.\\w$])(${keys})\\s*:\\s*[^,;\\n}]*\\?[^;\\n}]*(['"\`])([^'"\`]+)\\2`, 'g');
  // `cancelReason || 'Cancelled'` — the defaulting form, which is how the cancel literal survived
  // review: there *was* an input, it simply had a fallback nobody noticed.
  const asFallback = new RegExp(`\\b\\w*[Rr]eason\\w*\\s*\\|\\|\\s*(['"\`])([^'"\`]+)\\1`, 'g');

  const found: string[] = [];
  for (const match of source.matchAll(asProperty)) {
    const value = match[3];
    if (value.trim() === '' || HONEST_LITERALS.includes(value)) continue;
    found.push(match[0]);
  }
  for (const match of source.matchAll(asTernary)) {
    if (HONEST_LITERALS.includes(match[3])) continue;
    found.push(match[0]);
  }
  for (const match of source.matchAll(asFallback)) {
    if (HONEST_LITERALS.includes(match[2])) continue;
    found.push(match[0]);
  }
  return found;
}

describe('no screen fabricates a reason', () => {
  it.each(DESTRUCTIVE_SOURCES)('%s sends no invented reason', (relative) => {
    const file = path.join(root, relative);
    // A renamed or deleted file must fail loudly rather than silently stop being checked.
    expect(fs.existsSync(file)).toBe(true);

    const offenders = offendingLines(withoutComments(fs.readFileSync(file, 'utf8')));

    expect(offenders).toEqual([]);
  });

  it('detects the literals this register removed, so the check is not vacuous', () => {
    // The four real ones, exactly as they were written before #126.
    expect(offendingLines("doAction('reject', url, 'POST', { rejectionReason: 'Rejected' })"))
      .toHaveLength(1);
    expect(offendingLines("body: JSON.stringify({ reason: 'Removed from the shortlist' })"))
      .toHaveLength(1);
    expect(offendingLines("reason: cancelReason || 'Cancelled',")).toHaveLength(1);
    // Found by this very check rather than by the audit — see InterviewSummaryPanel.
    expect(offendingLines("reason: rescheduleReason || 'Rescheduled',")).toHaveLength(1);
    expect(offendingLines("{ reason: next ? 'Shortlisted from the record' : 'Removed' }"))
      .toHaveLength(1);
  });

  it('permits a reason that came from a variable, which is the whole point', () => {
    expect(offendingLines('{ rejectionReason: reason }')).toEqual([]);
    expect(offendingLines('{ reason: trimmed }')).toEqual([]);
    expect(offendingLines("setActionData({ ...actionData, [REASON_FIELD[actionType]]: e.target.value })"))
      .toEqual([]);
  });

  it('permits the honest provenance literal on the reversible direction', () => {
    expect(offendingLines("reason: 'Shortlisted from the candidate record'")).toEqual([]);
  });

  it('permits a display fallback that says a reason is missing', () => {
    // Reporting the absence is the opposite of fabricating a value, and must stay allowed.
    expect(offendingLines(
      "{score.overrideReason?.trim() ? score.overrideReason : 'no reason recorded'}",
    )).toEqual([]);
  });

  it('reads past a comment that quotes the old literal', () => {
    const commented = `
      // This used to send { rejectionReason: 'Rejected' } — a literal nobody typed.
      /* and reason: cancelReason || 'Cancelled' before that */
      onConfirm={(reason) => doAction({ rejectionReason: reason })}
    `;
    expect(offendingLines(withoutComments(commented))).toEqual([]);
  });

  it('does not let window.prompt back in as a reason capture', () => {
    // Not styleable, not translatable, and suppressed outright by some browsers — a rejection that
    // silently does nothing. It was the job-posting detail page's entire confirmation step.
    for (const relative of DESTRUCTIVE_SOURCES) {
      const text = withoutComments(fs.readFileSync(path.join(root, relative), 'utf8'));
      expect(text).not.toContain('window.prompt');
    }
  });
});
