/**
 * Register #126 — the reason box on the offer action modal.
 *
 * The textarea's `value` read `actionData.reason || actionData.notes ||
 * actionData.candidateCounterOffer || actionData.escalationReason`, while its `onChange` wrote
 * `approvalNotes` / `rejectionReason` / `withdrawalReason` / `declineReason` /
 * `candidateCounterOffer` / `escalationReason`. Only `negotiate` and `escalate` appeared in both
 * lists, so four of the six actions rendered a **permanently empty box** as the user typed —
 * `reason` and `notes` were keys nothing ever wrote.
 *
 * It was not merely invisible, either — that was the first reading, and testing against the old
 * wiring disproved it. A controlled textarea stuck at `''` reports only the character just typed as
 * `e.target.value`, so every keystroke replaced the state with one letter and the API received the
 * *last character* rather than the sentence. The 'sends the reason' case below fails against the old
 * code for exactly that reason, which is why it is worth keeping alongside the render assertion.
 */
import React from 'react';
import { render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import OfferManagement from '@/components/OfferManagement';

const mockApiFetch = jest.fn();
const mockToast = jest.fn();

jest.mock('@/lib/api-fetch', () => ({
  apiFetch: (...args: unknown[]) => mockApiFetch(...args),
}));

jest.mock('@/components/Toast', () => ({
  useToast: () => ({ toast: mockToast }),
}));

jest.mock('@/contexts/AuthContext', () => ({
  useAuth: () => ({ user: { id: 'u1', role: 'ADMIN' } }),
}));

jest.mock('@/services/eSignatureService', () => ({
  eSignatureService: {
    getStatus: jest.fn().mockRejectedValue(new Error('not used')),
    getProvider: jest.fn().mockResolvedValue({ provider: 'local', simulated: true }),
    sendForSignature: jest.fn(),
    simulateSign: jest.fn(),
    downloadSignedDocument: jest.fn(),
  },
}));

function ok(body: unknown) {
  return Promise.resolve({
    ok: true,
    status: 200,
    json: () => Promise.resolve(body),
    text: () => Promise.resolve(JSON.stringify(body)),
  });
}

// SENT, so an ADMIN sees "Withdraw" — see canPerformAction.
const SENT_OFFER = {
  id: '5',
  status: 'SENT',
  jobTitle: 'Project Manager',
  department: 'Post-Investment Monitoring',
  baseSalary: 950000,
  currency: 'ZAR',
  version: 1,
  offerNumber: 'OFF-5',
  application: { id: 5, applicant: { fullName: 'Michael Botha' } },
};

beforeEach(() => {
  mockApiFetch.mockReset();
  mockToast.mockReset();
  mockApiFetch.mockImplementation((path: string) => {
    if (path.startsWith('/api/offers/search')) {
      return ok({ content: [SENT_OFFER], totalPages: 1, totalElements: 1 });
    }
    if (path.startsWith('/api/offers/summary')) {
      return ok({ countsByStatus: { SENT: 1 }, total: 1, withCandidate: 1 });
    }
    return ok({});
  });
});

async function openWithdrawModal() {
  // The default tab is 'expiring', which selects on expiry date; this fixture has none. The
  // component deep-links its tab from the URL (?tab=all), which is the supported way in.
  window.history.replaceState({}, '', '/offers?tab=all');
  render(<OfferManagement />);
  const withdraw = await screen.findByRole('button', { name: 'Withdraw' });
  await userEvent.click(withdraw);
  return screen.getByRole('textbox', { name: /withdrawal reason/i });
}

describe('OfferManagement — the action reason box', () => {
  it('shows the text the user types', async () => {
    const box = await openWithdrawModal();

    await userEvent.type(box, 'Funding for the post was reallocated');

    // Against the old wiring this read '' no matter what was typed.
    expect(box).toHaveValue('Funding for the post was reallocated');
  });

  it('keeps Confirm disabled until the reason is given', async () => {
    const box = await openWithdrawModal();
    const confirm = screen.getByRole('button', { name: /confirm withdraw/i });

    expect(confirm).toBeDisabled();

    await userEvent.type(box, '   ');
    expect(confirm).toBeDisabled();

    await userEvent.type(box, 'Funding reallocated');
    expect(confirm).toBeEnabled();
  });

  it('sends the reason under the key the API reads', async () => {
    const box = await openWithdrawModal();

    await userEvent.type(box, 'Funding reallocated');
    await userEvent.click(screen.getByRole('button', { name: /confirm withdraw/i }));

    await waitFor(() => {
      const call = mockApiFetch.mock.calls.find(
        ([path]) => typeof path === 'string' && path.includes('/withdraw'),
      );
      expect(call).toBeDefined();
      expect(JSON.parse(call![1].body)).toEqual({ withdrawalReason: 'Funding reallocated' });
    });
  });

  it('starts empty again on the next action rather than carrying the last reason over', async () => {
    const box = await openWithdrawModal();
    await userEvent.type(box, 'Funding reallocated');

    await userEvent.click(screen.getByRole('button', { name: /^cancel$/i }));
    await userEvent.click(screen.getByRole('button', { name: 'Withdraw' }));

    expect(screen.getByRole('textbox', { name: /withdrawal reason/i })).toHaveValue('');
  });
});
