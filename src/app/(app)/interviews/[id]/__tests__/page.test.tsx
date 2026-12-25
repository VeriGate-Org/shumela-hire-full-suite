import React from 'react';
import { render, screen, waitFor } from '@testing-library/react';
import InterviewDetailPage from '../ClientPage';

/**
 * Register #106: the row/calendar click in the interviews list had nowhere real to go —
 * `handleInterviewSelect` only ever set component state nothing read. This is the destination:
 * fetches the one interview by id, resolves its interviewer's name off the same roster the
 * scheduling wizard already uses (the record itself never gets `interviewerName` populated —
 * register #103 found the identical gap for the reports export), and reuses
 * `InterviewSummaryPanel` — pre-expanded to this interview — for everything else.
 */

const mockPush = jest.fn();
let currentPath = '/interviews/int-77';
jest.mock('next/navigation', () => ({
  usePathname: () => currentPath,
  useRouter: () => ({ push: mockPush }),
}));

// Every member a no-op — IdentityBand/PageWrapper call clearSectionLabel/clearParent on unmount,
// which a hand-listed mock would not declare (same pitfall the reports page test's own comment
// documents).
const pageHeading = new Proxy({} as Record<string, jest.Mock>, {
  get: (target, key: string) => (target[key] ??= jest.fn()),
});
jest.mock('@/contexts/PageHeadingContext', () => ({
  usePageHeading: () => pageHeading,
}));

jest.mock('@/contexts/AuthContext', () => ({
  useAuth: () => ({ user: { id: 'u1', role: 'ADMIN' } }),
}));

jest.mock('@/components/Toast', () => ({
  useToast: () => ({ toast: jest.fn() }),
}));

const mockApiFetch = jest.fn();
jest.mock('@/lib/api-fetch', () => ({
  apiFetch: (...args: unknown[]) => mockApiFetch(...args),
}));

function ok(body: unknown) {
  return Promise.resolve({ ok: true, status: 200, json: () => Promise.resolve(body) });
}

const INTERVIEW = {
  id: 'int-77',
  title: 'Technical round',
  type: 'VIDEO',
  round: 'TECHNICAL',
  status: 'COMPLETED',
  scheduledAt: '2026-12-01T09:00:00',
  durationMinutes: 60,
  interviewerId: 'u-9',
  application: {
    id: 'app-5',
    applicant: { name: 'Thabo', surname: 'Nkosi' },
    jobPosting: { title: 'Backend Engineer' },
  },
};

function stubLoad() {
  mockApiFetch.mockImplementation((url: string) => {
    if (url === '/api/interviews/int-77') return ok(INTERVIEW);
    if (url === '/api/auth/interviewers') return ok([{ id: 'u-9', name: 'Lerato Mokoena', email: 'l@x.com', role: 'Interviewer' }]);
    if (url === '/api/interviews/application/app-5') return ok([INTERVIEW]);
    if (url === '/api/interviews/int-77/feedbacks') return ok([]);
    return ok([]);
  });
}

beforeEach(() => {
  mockApiFetch.mockReset();
  mockPush.mockReset();
  currentPath = '/interviews/int-77';
  stubLoad();
});

describe('interview details page', () => {
  it('shows the candidate, job, and resolved interviewer name for the real interview', async () => {
    render(<InterviewDetailPage />);

    await screen.findByText('Thabo Nkosi');
    expect(screen.getByText(/Backend Engineer/)).toBeInTheDocument();
    await waitFor(() => expect(screen.getByText(/Interviewer: Lerato Mokoena/)).toBeInTheDocument());
  });

  it('shows a not-found state for an interview that does not exist', async () => {
    mockApiFetch.mockImplementation((url: string) => {
      if (url === '/api/interviews/int-77') return Promise.resolve({ ok: false, status: 404 });
      return ok([]);
    });
    render(<InterviewDetailPage />);

    await waitFor(() => expect(screen.getAllByText('Interview Not Found').length).toBeGreaterThan(0));
  });
});
