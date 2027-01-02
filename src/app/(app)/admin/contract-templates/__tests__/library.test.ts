import {
  addClause,
  cloneClauses,
  describeAsrClause,
  moveClause,
  newClause,
  removeClauseAt,
  renumber,
  updateClauseAt,
} from '../library';
import { ContractClause } from '@/types/contractTemplate';

const clause = (clauseNumber: string, sortOrder: number, overrides: Partial<ContractClause> = {}): ContractClause => ({
  clauseNumber,
  heading: null,
  bodyTemplate: `Body of clause ${clauseNumber}`,
  sortOrder,
  conditional: false,
  conditionKey: null,
  ...overrides,
});

describe('newClause', () => {
  it('starts blank rather than guessing a clause number or body', () => {
    const c = newClause(0);
    expect(c.clauseNumber).toBe('');
    expect(c.bodyTemplate).toBe('');
    expect(c.conditional).toBe(false);
  });
});

describe('clause list mutations', () => {
  it('renumbers sortOrder to match array position, leaving clauseNumber untouched', () => {
    const clauses = [clause('9', 5), clause('9.1', 9)];
    const renumbered = renumber(clauses);
    expect(renumbered.map((c) => c.sortOrder)).toEqual([0, 1]);
    expect(renumbered.map((c) => c.clauseNumber)).toEqual(['9', '9.1']);
  });

  it('adds a blank clause at the end with the next sortOrder', () => {
    const clauses = addClause([clause('1', 0)]);
    expect(clauses).toHaveLength(2);
    expect(clauses[1].sortOrder).toBe(1);
    expect(clauses[1].clauseNumber).toBe('');
  });

  it('removes a clause and closes the sortOrder gap', () => {
    const clauses = removeClauseAt([clause('1', 0), clause('2', 1), clause('3', 2)], 1);
    expect(clauses).toHaveLength(2);
    expect(clauses.map((c) => c.sortOrder)).toEqual([0, 1]);
    expect(clauses.map((c) => c.clauseNumber)).toEqual(['1', '3']);
  });

  it('updates only the targeted clause', () => {
    const clauses = updateClauseAt([clause('1', 0), clause('2', 1)], 1, { bodyTemplate: 'changed' });
    expect(clauses[0].bodyTemplate).toBe('Body of clause 1');
    expect(clauses[1].bodyTemplate).toBe('changed');
  });

  it('moves a clause down and renumbers both affected rows, leaving clauseNumber as-is', () => {
    const clauses = moveClause([clause('1', 0), clause('2', 1)], 0, 1);
    expect(clauses.map((c) => c.clauseNumber)).toEqual(['2', '1']);
    expect(clauses.map((c) => c.sortOrder)).toEqual([0, 1]);
  });

  it('refuses to move the last clause further down', () => {
    const clauses = [clause('1', 0), clause('2', 1)];
    expect(moveClause(clauses, 1, 1)).toBe(clauses);
  });

  it('refuses to move the first clause further up', () => {
    const clauses = [clause('1', 0), clause('2', 1)];
    expect(moveClause(clauses, 0, -1)).toBe(clauses);
  });

  it('clones so editing a loaded revision cannot mutate the row it was opened from', () => {
    const original = [clause('1', 0)];
    const cloned = cloneClauses(original);
    cloned[0].bodyTemplate = 'changed';
    expect(original[0].bodyTemplate).toBe('Body of clause 1');
  });
});

describe('describeAsrClause', () => {
  it('says there is no ASR clause when nothing in the draft is conditioned on it', () => {
    const result = describeAsrClause([clause('1', 0)], true);
    expect(result.hasAsrClause).toBe(false);
    expect(result.included).toBe(false);
  });

  it('says the clause is included when conditional and the offer has it applicable', () => {
    const clauses = [clause('3.1', 0, { conditional: true, conditionKey: 'ASR_CLAUSE' })];
    const result = describeAsrClause(clauses, true);
    expect(result.hasAsrClause).toBe(true);
    expect(result.included).toBe(true);
  });

  it('says the clause is omitted when conditional and the offer does not have it applicable', () => {
    const clauses = [clause('3.1', 0, { conditional: true, conditionKey: 'ASR_CLAUSE' })];
    const result = describeAsrClause(clauses, false);
    expect(result.hasAsrClause).toBe(true);
    expect(result.included).toBe(false);
  });

  it('ignores a clause conditioned on a different, unrecognised key', () => {
    const clauses = [clause('3.1', 0, { conditional: true, conditionKey: 'SOMETHING_ELSE' })];
    const result = describeAsrClause(clauses, true);
    expect(result.hasAsrClause).toBe(false);
  });
});
