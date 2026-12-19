import React from 'react';
import { render, screen } from '@testing-library/react';
import VerificationStatusSummary, { VerificationSummary } from '../VerificationStatusSummary';

function summary(overrides: Partial<VerificationSummary> = {}): VerificationSummary {
  return {
    applicationId: 1,
    requiredCheckTypes: ['ID_VERIFICATION', 'CRIMINAL_CHECK', 'CREDIT_CHECK'],
    enforceCheckCompletion: false,
    checks: [],
    clearCount: 0,
    totalRequired: 3,
    hasAdverse: false,
    allClear: false,
    noneStarted: true,
    ...overrides,
  };
}

describe('VerificationStatusSummary', () => {
  // The bug this redesign fixes: three types bundled into one row that is still IN_PROGRESS
  // overall must not all read as "in progress" once the provider has already cleared some of
  // them in resultsJson.
  it('shows a type the provider already cleared as completed, even while the row is still in progress overall', () => {
    render(
      <VerificationStatusSummary
        summary={summary({
          noneStarted: false,
          checks: [
            {
              id: 1,
              referenceId: 'DA-1',
              checkTypes: '["ID_VERIFICATION","CRIMINAL_CHECK","CREDIT_CHECK"]',
              status: 'IN_PROGRESS',
              overallResult: null,
              resultsJson: JSON.stringify({
                ID_VERIFICATION: { status: 'CLEAR' },
                CRIMINAL_CHECK: { status: 'CLEAR' },
              }),
            },
          ],
        })}
      />,
    );

    expect(screen.getAllByText('Completed')).toHaveLength(2);
    expect(screen.getByText('In progress')).toBeInTheDocument();
  });

  it('says nothing is configured rather than rendering an empty card', () => {
    render(<VerificationStatusSummary summary={summary({ requiredCheckTypes: [], totalRequired: 0 })} />);

    expect(screen.getByText(/no verification checks configured/i)).toBeInTheDocument();
  });

  it('shows the initiate action only when nothing has started yet', () => {
    const onInitiate = jest.fn();
    render(<VerificationStatusSummary summary={summary({ noneStarted: true })} onInitiateChecks={onInitiate} />);

    expect(screen.getByRole('button', { name: /initiate verification checks/i })).toBeInTheDocument();
  });

  it('hides the initiate action once checks have started', () => {
    const onInitiate = jest.fn();
    render(
      <VerificationStatusSummary
        summary={summary({
          noneStarted: false,
          checks: [{ id: 1, referenceId: 'DA-1', checkTypes: '["ID_VERIFICATION"]', status: 'IN_PROGRESS', overallResult: null }],
        })}
        onInitiateChecks={onInitiate}
      />,
    );

    expect(screen.queryByRole('button', { name: /initiate verification checks/i })).not.toBeInTheDocument();
  });
});
