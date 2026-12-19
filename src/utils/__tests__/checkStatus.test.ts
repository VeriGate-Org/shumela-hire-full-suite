import { resolveCheckTypeStatus, countClearCheckTypes, CheckStatusRow } from '../checkStatus';

describe('resolveCheckTypeStatus', () => {
  it('falls back to the row-level status when no per-type results exist yet', () => {
    const checks: CheckStatusRow[] = [
      { checkTypes: '["ID_VERIFICATION","CRIMINAL_CHECK"]', status: 'IN_PROGRESS', overallResult: null },
    ];

    expect(resolveCheckTypeStatus('ID_VERIFICATION', checks)).toBe('IN_PROGRESS');
    expect(resolveCheckTypeStatus('CRIMINAL_CHECK', checks)).toBe('IN_PROGRESS');
  });

  // The bug this utility exists to fix: a row bundling three types, still IN_PROGRESS overall,
  // must not report a type the provider already cleared as still "in progress".
  it('reports a type the provider already cleared, even while sibling types on the same row are still pending', () => {
    const checks: CheckStatusRow[] = [
      {
        checkTypes: '["ID_VERIFICATION","CRIMINAL_CHECK","CREDIT_CHECK"]',
        status: 'IN_PROGRESS',
        overallResult: null,
        resultsJson: JSON.stringify({
          ID_VERIFICATION: { status: 'CLEAR' },
          CRIMINAL_CHECK: { status: 'CLEAR' },
        }),
      },
    ];

    expect(resolveCheckTypeStatus('ID_VERIFICATION', checks)).toBe('CLEAR');
    expect(resolveCheckTypeStatus('CRIMINAL_CHECK', checks)).toBe('CLEAR');
    expect(resolveCheckTypeStatus('CREDIT_CHECK', checks)).toBe('IN_PROGRESS');
  });

  it('reports an adverse per-type result even if the row has not completed overall', () => {
    const checks: CheckStatusRow[] = [
      {
        checkTypes: '["CRIMINAL_CHECK"]',
        status: 'IN_PROGRESS',
        overallResult: null,
        resultsJson: JSON.stringify({ CRIMINAL_CHECK: { status: 'ADVERSE' } }),
      },
    ];

    expect(resolveCheckTypeStatus('CRIMINAL_CHECK', checks)).toBe('ADVERSE');
  });

  it('reports PENDING for a type no row has requested at all', () => {
    expect(resolveCheckTypeStatus('QUALIFICATION_VERIFICATION', [])).toBe('PENDING');
  });

  it('a malformed resultsJson falls back to the row-level status rather than throwing', () => {
    const checks: CheckStatusRow[] = [
      {
        checkTypes: '["ID_VERIFICATION"]',
        status: 'COMPLETED',
        overallResult: 'CLEAR',
        resultsJson: 'not valid json',
      },
    ];

    expect(resolveCheckTypeStatus('ID_VERIFICATION', checks)).toBe('CLEAR');
  });
});

describe('countClearCheckTypes', () => {
  it('counts per-type clears, not whole rows', () => {
    const checks: CheckStatusRow[] = [
      {
        checkTypes: '["ID_VERIFICATION","CRIMINAL_CHECK"]',
        status: 'IN_PROGRESS',
        overallResult: null,
        resultsJson: JSON.stringify({ ID_VERIFICATION: { status: 'CLEAR' } }),
      },
    ];

    expect(countClearCheckTypes(['ID_VERIFICATION', 'CRIMINAL_CHECK'], checks)).toBe(1);
  });
});
