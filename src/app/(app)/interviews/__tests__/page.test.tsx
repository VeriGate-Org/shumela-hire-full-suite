import React from 'react';
import { render, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import InterviewsPage from '../page';

/**
 * Two fixes to the write-up banner, register items pending:
 *
 * <p>1. "Schedule Interview" used to render twice whenever there were outstanding write-ups — the
 * header's own action button, plus an identical shortcut inside the banner. Only the header one
 * earns its place; the banner now asks about write-ups alone.
 *
 * <p>2. "Chase write-ups" fired every outstanding request-feedback call with no preview. It now
 * opens a checklist of who is about to be chased, pre-checked, and only chases what is still
 * checked when confirmed.
 */

const mockPush = jest.fn();
jest.mock('next/navigation', () => ({
  useRouter: () => ({ push: mockPush }),
}));

jest.mock('@/contexts/AuthContext', () => ({
  useAuth: () => ({ user: { id: 'u1', role: 'ADMIN' } }),
}));

const mockToast = jest.fn();
jest.mock('@/components/Toast', () => ({
  useToast: () => ({ toast: mockToast }),
}));

jest.mock('@/services/interviewQuestionBankService', () => ({
  interviewQuestionBankService: {
    getGenericSets: () => Promise.resolve([]),
  },
}));

// Neither is under test here, and AiAssistPanel's FeatureGate would otherwise need its own
// context wired up just to stay collapsed.
jest.mock('@/components/ai/AiAssistPanel', () => ({
  __esModule: true,
  default: () => null,
}));
jest.mock('@/components/ai/AiInterviewQuestionGenerator', () => ({
  __esModule: true,
  default: () => null,
}));

const mockApiFetch = jest.fn();
jest.mock('@/lib/api-fetch', () => ({
  apiFetch: (...args: unknown[]) => mockApiFetch(...args),
}));

function ok(body: unknown) {
  return Promise.resolve({ ok: true, json: () => Promise.resolve(body) });
}

const SUMMARY = {
  countsByStatus: { COMPLETED: 2, SCHEDULED: 1 },
  total: 3,
  awaitingWriteUp: 2,
  slotPassed: 0,
  nextSevenDays: 0,
  today: 0,
  oldestWriteUpDays: 5,
  awaitingWriteUpIds: ['11', '22'],
};

const INTERVIEW_A = {
  id: 11,
  title: 'Technical round',
  type: 'VIDEO',
  status: 'COMPLETED',
  scheduledAt: '2026-12-01T09:00:00',
  requiresFeedback: true,
  application: {
    applicant: { name: 'Thabo', surname: 'Nkosi' },
    jobPosting: { title: 'Backend Engineer' },
  },
};

const INTERVIEW_B = {
  id: 22,
  title: 'Panel round',
  type: 'ONSITE',
  status: 'COMPLETED',
  scheduledAt: '2026-12-02T09:00:00',
  requiresFeedback: true,
  application: {
    applicant: { name: 'Lerato', surname: 'Mokoena' },
    jobPosting: { title: 'Data Analyst' },
  },
};

function stubLoad() {
  mockApiFetch.mockImplementation((url: string, init?: RequestInit) => {
    if (url === '/api/interviews/summary') return ok(SUMMARY);
    if (url === '/api/interviews') return ok([INTERVIEW_A, INTERVIEW_B]);
    if (init?.method === 'POST' && url.endsWith('/request-feedback')) {
      return Promise.resolve({ ok: true });
    }
    return ok([]);
  });
}

beforeEach(() => {
  mockApiFetch.mockReset();
  mockPush.mockReset();
  mockToast.mockReset();
  stubLoad();
});

describe('interviews page — write-up banner', () => {
  it('offers Schedule Interview once, not twice, when write-ups are outstanding', async () => {
    render(<InterviewsPage />);

    await screen.findByText(/finished and nobody has written/i);

    expect(screen.getAllByRole('button', { name: /schedule interview/i })).toHaveLength(1);
  });

  it('shows who will be chased, pre-checked, and only chases what stays checked', async () => {
    const user = userEvent.setup();
    render(<InterviewsPage />);

    await screen.findByText(/finished and nobody has written/i);
    await user.click(screen.getByRole('button', { name: /chase write-ups/i }));

    const dialog = await screen.findByRole('dialog', { name: /chase write-ups/i });
    const thabo = within(dialog).getByText('Thabo Nkosi').closest('label') as HTMLElement;
    const lerato = within(dialog).getByText('Lerato Mokoena').closest('label') as HTMLElement;
    expect(within(thabo).getByRole('checkbox')).toBeChecked();
    expect(within(lerato).getByRole('checkbox')).toBeChecked();

    await user.click(within(lerato).getByRole('checkbox'));
    expect(within(lerato).getByRole('checkbox')).not.toBeChecked();

    await user.click(within(dialog).getByRole('button', { name: /^chase 1 panel$/i }));

    await waitFor(() => expect(mockToast).toHaveBeenCalled());
    const chased = mockApiFetch.mock.calls
      .map(([url]) => url as string)
      .filter((url) => url.endsWith('/request-feedback'));
    expect(chased).toEqual(['/api/interviews/11/request-feedback']);
  });

  it('chases nobody and makes no request when every row is unchecked', async () => {
    const user = userEvent.setup();
    render(<InterviewsPage />);

    await screen.findByText(/finished and nobody has written/i);
    await user.click(screen.getByRole('button', { name: /chase write-ups/i }));

    const dialog = await screen.findByRole('dialog', { name: /chase write-ups/i });
    for (const checkbox of within(dialog).getAllByRole('checkbox')) {
      await user.click(checkbox);
    }

    expect(within(dialog).getByRole('button', { name: /^chase panels$/i })).toBeDisabled();
  });
});
