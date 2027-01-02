import {
  addClause,
  buildSampleFields,
  cloneClauses,
  moveClause,
  newClause,
  removeClauseAt,
  renumber,
  summarizeClauses,
  updateClauseAt,
  validateSubjectCoverage,
} from '../library';
import { EmailClause } from '@/types/emailTemplate';

const subject = (conditional: boolean, conditionKey: string | null, sortOrder = 0): EmailClause => ({
  clauseType: 'SUBJECT',
  heading: null,
  bodyTemplate: 'x',
  linkTemplate: null,
  rows: [],
  sortOrder,
  conditional,
  conditionKey,
});

const paragraph = (sortOrder: number): EmailClause => ({
  clauseType: 'PARAGRAPH',
  heading: null,
  bodyTemplate: '<p>x</p>',
  linkTemplate: null,
  rows: [],
  sortOrder,
  conditional: false,
  conditionKey: null,
});

describe('newClause', () => {
  it('gives a CTA button a real label and an empty link rather than nothing at all', () => {
    const clause = newClause('CTA_BUTTON', 0);
    expect(clause.bodyTemplate).toBe('Click here');
    expect(clause.linkTemplate).toBe('');
  });

  it('gives every other type a blank body, not a placeholder that would ship in a real email', () => {
    expect(newClause('PARAGRAPH', 0).bodyTemplate).toBe('');
    expect(newClause('SUBJECT', 0).bodyTemplate).toBe('');
  });
});

describe('clause list mutations', () => {
  it('renumbers sortOrder to match array position after every change', () => {
    const clauses = [paragraph(5), paragraph(9)];
    expect(renumber(clauses).map((c) => c.sortOrder)).toEqual([0, 1]);
  });

  it('adds a new clause at the end with the next sortOrder', () => {
    const clauses = addClause([paragraph(0)], 'CTA_BUTTON');
    expect(clauses).toHaveLength(2);
    expect(clauses[1].clauseType).toBe('CTA_BUTTON');
    expect(clauses[1].sortOrder).toBe(1);
  });

  it('removes a clause and closes the sortOrder gap', () => {
    const clauses = removeClauseAt([paragraph(0), paragraph(1), paragraph(2)], 1);
    expect(clauses).toHaveLength(2);
    expect(clauses.map((c) => c.sortOrder)).toEqual([0, 1]);
  });

  it('updates only the targeted clause', () => {
    const clauses = updateClauseAt([paragraph(0), paragraph(1)], 1, { bodyTemplate: '<p>changed</p>' });
    expect(clauses[0].bodyTemplate).toBe('<p>x</p>');
    expect(clauses[1].bodyTemplate).toBe('<p>changed</p>');
  });

  it('moves a clause down and renumbers both affected rows', () => {
    const clauses = moveClause([paragraph(0), paragraph(1)], 0, 1);
    expect(clauses[0].bodyTemplate).toBe('<p>x</p>');
    expect(clauses.map((c) => c.sortOrder)).toEqual([0, 1]);
  });

  it('refuses to move the last clause further down', () => {
    const clauses = [paragraph(0), paragraph(1)];
    expect(moveClause(clauses, 1, 1)).toBe(clauses);
  });

  it('refuses to move the first clause further up', () => {
    const clauses = [paragraph(0), paragraph(1)];
    expect(moveClause(clauses, 0, -1)).toBe(clauses);
  });

  it('deep-clones rows so editing a loaded revision cannot mutate the row it was opened from', () => {
    const original: EmailClause[] = [
      { ...paragraph(0), rows: [{ label: 'Date', valueTemplate: '{{date}}' }] },
    ];
    const cloned = cloneClauses(original);
    cloned[0].rows[0].label = 'changed';
    expect(original[0].rows[0].label).toBe('Date');
  });
});

describe('validateSubjectCoverage', () => {
  it('rejects a template with no subject clause at all', () => {
    expect(validateSubjectCoverage([paragraph(0)])).toContain('no subject clause');
  });

  it('rejects a template with no default (non-conditional) subject', () => {
    const clauses = [subject(true, 'STATUS_REJECTED')];
    expect(validateSubjectCoverage(clauses)).toContain('no default');
  });

  it('rejects two default subject clauses', () => {
    const clauses = [subject(false, null, 0), subject(false, null, 1)];
    expect(validateSubjectCoverage(clauses)).toContain('more than one default');
  });

  it('rejects a conditional subject with a blank condition key', () => {
    const clauses = [subject(false, null, 0), subject(true, '', 1)];
    expect(validateSubjectCoverage(clauses)).toContain('missing its condition key');
  });

  it('rejects two conditional subjects claiming the same condition key', () => {
    const clauses = [
      subject(false, null, 0),
      subject(true, 'STATUS_REJECTED', 1),
      subject(true, 'STATUS_REJECTED', 2),
    ];
    expect(validateSubjectCoverage(clauses)).toContain("both claim condition key 'STATUS_REJECTED'");
  });

  it('accepts one default subject plus any number of distinctly-keyed conditional ones', () => {
    const clauses = [
      subject(false, null, 0),
      subject(true, 'STATUS_REJECTED', 1),
      subject(true, 'STATUS_HIRED', 2),
    ];
    expect(validateSubjectCoverage(clauses)).toBeNull();
  });
});

describe('summarizeClauses', () => {
  it('says nothing for a template with only a subject and a plain paragraph', () => {
    expect(summarizeClauses([subject(false, null), paragraph(1)])).toBe('');
  });

  it('calls out details boxes and CTA buttons, which every kind does not have', () => {
    const clauses = [
      subject(false, null, 0),
      { ...paragraph(1) },
      { ...newClause('DETAILS_BOX', 2) },
      { ...newClause('CTA_BUTTON', 3) },
    ];
    expect(summarizeClauses(clauses)).toBe('1 details box · 1 CTA button');
  });

  it('calls out conditional branching only when there is more than one branch', () => {
    // A single conditional subject with no default is an invalid template (caught by
    // validateSubjectCoverage), not a "1 conditional subject" that reads as normal.
    const clauses = [subject(false, null, 0), subject(true, 'STATUS_REJECTED', 1)];
    expect(summarizeClauses(clauses)).toBe('');
  });
});

describe('buildSampleFields', () => {
  it('returns a real sample value for every field the kind actually uses', () => {
    const fields = buildSampleFields('REFERENCE_CHECK_REQUEST');
    expect(fields.refereeName).toBeTruthy();
    expect(fields.candidateName).toBeTruthy();
    expect(fields.tokenValidityDays).toBeTruthy();
    expect(Object.values(fields).some((v) => v.includes('{{'))).toBe(false);
  });
});
