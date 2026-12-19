import React from 'react';
import { render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import VerificationStatusSummary, { VerificationSummary } from '../VerificationStatusSummary';

const apiFetch = jest.fn();
jest.mock('@/lib/api-fetch', () => ({
  apiFetch: (...args: unknown[]) => apiFetch(...args),
  refusalMessage: async (response: { json: () => Promise<{ message?: string; error?: string }> }) => {
    const body: { message?: string; error?: string } = await response.json().catch(() => ({}));
    return body.message ?? body.error ?? 'HTTP error';
  },
}));

const response = (status: number, body: unknown) => ({
  ok: status >= 200 && status < 300,
  status,
  json: async () => body,
  blob: async () => new Blob([JSON.stringify(body)]),
});

function mockConsents(consents: unknown[]) {
  apiFetch.mockImplementation((url: string) => {
    if (url.includes('/consent-requests')) return Promise.resolve(response(200, consents));
    return Promise.resolve(response(200, {}));
  });
}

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
  beforeEach(() => {
    apiFetch.mockReset();
    mockConsents([]);
  });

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

  it('always shows the Dots Africa credit line', async () => {
    render(<VerificationStatusSummary summary={summary()} />);

    expect(await screen.findByText(/powered by dots africa/i)).toBeInTheDocument();
  });

  it('links through to manage consent instead of offering to initiate, while unsigned', async () => {
    mockConsents([{ id: 'consent-1', consentType: 'DOTS_BACKGROUND_CHECK', status: 'SENT' }]);

    render(<VerificationStatusSummary summary={summary()} />);

    const link = await screen.findByRole('link', { name: /manage consent/i });
    expect(link).toHaveAttribute('href', '/applications/1');
    expect(screen.queryByRole('button', { name: /initiate checks/i })).not.toBeInTheDocument();
  });

  it('offers to initiate every required type at once, once consent is signed', async () => {
    mockConsents([{ id: 'consent-1', consentType: 'DOTS_BACKGROUND_CHECK', status: 'SIGNED' }]);
    const user = userEvent.setup();

    render(
      <VerificationStatusSummary
        summary={summary()}
        candidateName="Thandi Candidate"
        candidateEmail="thandi@example.com"
      />,
    );

    const button = await screen.findByRole('button', { name: /initiate checks/i });
    apiFetch.mockImplementation((url: string) => {
      if (url.includes('/initiate')) return Promise.resolve(response(201, {}));
      return Promise.resolve(response(200, {}));
    });
    await user.click(button);

    await waitFor(() => {
      expect(apiFetch).toHaveBeenCalledWith(
        '/api/background-checks/applications/1/initiate',
        expect.objectContaining({
          method: 'POST',
          body: JSON.stringify({
            candidateName: 'Thandi Candidate',
            candidateEmail: 'thandi@example.com',
            checkTypes: ['ID_VERIFICATION', 'CRIMINAL_CHECK', 'CREDIT_CHECK'],
          }),
        }),
      );
    });
  });

  it('hides the initiate action once a check has started, offering Cancel instead', () => {
    render(
      <VerificationStatusSummary
        summary={summary({
          noneStarted: false,
          checks: [{ id: 1, referenceId: 'DA-1', checkTypes: '["ID_VERIFICATION"]', status: 'IN_PROGRESS', overallResult: null }],
        })}
      />,
    );

    expect(screen.queryByRole('button', { name: /initiate checks/i })).not.toBeInTheDocument();
    expect(screen.getByRole('button', { name: /^cancel$/i })).toBeInTheDocument();
  });

  it('cancels against the in-progress check\'s own reference id', async () => {
    const user = userEvent.setup();
    apiFetch.mockImplementation(() => Promise.resolve(response(200, {})));

    render(
      <VerificationStatusSummary
        summary={summary({
          noneStarted: false,
          checks: [{ id: 1, referenceId: 'DA-99', checkTypes: '["ID_VERIFICATION"]', status: 'IN_PROGRESS', overallResult: null }],
        })}
      />,
    );

    await user.click(screen.getByRole('button', { name: /^cancel$/i }));

    await waitFor(() => {
      expect(apiFetch).toHaveBeenCalledWith(
        '/api/background-checks/DA-99/cancel',
        expect.objectContaining({ method: 'POST' }),
      );
    });
  });

  it('offers Download Report once completed, not Cancel', () => {
    render(
      <VerificationStatusSummary
        summary={summary({
          noneStarted: false,
          allClear: true,
          clearCount: 3,
          checks: [{ id: 1, referenceId: 'DA-1', checkTypes: '["ID_VERIFICATION","CRIMINAL_CHECK","CREDIT_CHECK"]', status: 'COMPLETED', overallResult: 'CLEAR' }],
        })}
      />,
    );

    expect(screen.getByRole('button', { name: /download report/i })).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: /^cancel$/i })).not.toBeInTheDocument();
  });

  it('never offers any action when read-only', () => {
    render(
      <VerificationStatusSummary
        summary={summary({ noneStarted: true })}
        readOnly
      />,
    );

    expect(screen.queryByRole('button')).not.toBeInTheDocument();
    expect(screen.queryByRole('link')).not.toBeInTheDocument();
  });
});
