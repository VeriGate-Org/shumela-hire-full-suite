import React from 'react';
import { render, screen, waitFor, fireEvent } from '@testing-library/react';
import RequisitionDetailPage from '../ClientPage';

/**
 * Register #120: the preferred-candidate decision (register #115) had nowhere to be seen except
 * the comparison sub-screen. This confirms the requisition's own page now shows it too — via the
 * shared `PreferredCandidateBanner` — and that "Clear decision" works from here as well.
 */

const mockPush = jest.fn();
let currentPath = '/requisitions/req-1';
jest.mock('next/navigation', () => ({
  usePathname: () => currentPath,
  useRouter: () => ({ push: mockPush }),
}));

const pageHeading = new Proxy({} as Record<string, jest.Mock>, {
  get: (target, key: string) => (target[key] ??= jest.fn()),
});
jest.mock('@/contexts/PageHeadingContext', () => ({
  usePageHeading: () => pageHeading,
}));

jest.mock('@/contexts/AuthContext', () => ({
  useAuth: () => ({ user: { id: 'user-1', role: 'ADMIN' } }),
}));

const mockToast = jest.fn();
jest.mock('@/components/Toast', () => ({
  useToast: () => ({ toast: mockToast }),
}));

const mockApiFetch = jest.fn();
jest.mock('@/lib/api-fetch', () => ({
  apiFetch: (...args: unknown[]) => mockApiFetch(...args),
}));

function ok(body: unknown) {
  return Promise.resolve({ ok: true, status: 200, json: () => Promise.resolve(body) });
}

const BASE_REQUISITION = {
  id: 'req-1',
  jobTitle: 'Investment Analyst',
  department: 'Corporate Finance',
  location: 'Johannesburg',
  employmentType: 'PERMANENT',
  description: 'Real requisition description.',
  status: 'APPROVED',
  createdBy: 'user-9',
  createdAt: '2026-11-01T09:00:00',
  updatedAt: '2026-11-05T09:00:00',
  approvalHistory: [],
};

function stub(overrides: Record<string, unknown> = {}, applicationOverrides: Record<string, unknown> | null = {}) {
  mockApiFetch.mockImplementation((url: string, init?: RequestInit) => {
    if (url === '/api/requisitions/req-1' && (!init || init.method === undefined)) {
      return ok({ ...BASE_REQUISITION, ...overrides });
    }
    if (url === '/api/requisitions/req-1/routing') return Promise.resolve({ ok: false, status: 404 });
    if (url === '/api/requisitions/req-1/assigned-recruiters') return ok([]);
    if (url === '/api/requisitions/req-1/team') return ok([]);
    if (url === '/api/background-checks/check-types') return ok([]);
    if (url === '/api/auth/interviewers') return ok([]);
    if (url === '/api/applications/app-1') {
      return applicationOverrides ? ok({ id: 'app-1', applicantName: 'Zinhle Mthethwa', ...applicationOverrides })
        : Promise.resolve({ ok: false, status: 404 });
    }
    if (url === '/api/requisitions/req-1/candidate-comparison/preferred-candidate' && init?.method === 'DELETE') {
      return ok({});
    }
    return ok({});
  });
}

beforeEach(() => {
  mockApiFetch.mockReset();
  mockPush.mockReset();
  mockToast.mockReset();
  currentPath = '/requisitions/req-1';
});

describe('requisition detail page — preferred candidate banner', () => {
  it('shows no banner when no preferred candidate is set', async () => {
    stub();
    render(<RequisitionDetailPage />);

    await screen.findByText('Investment Analyst');
    expect(screen.queryByText(/is marked as the preferred candidate/)).not.toBeInTheDocument();
  });

  it('shows the real candidate name, justification and marked-by line when a preferred candidate is set', async () => {
    stub({
      preferredApplicationId: 'app-1',
      preferredCandidateJustification: 'Strongest technical interview',
      preferredCandidateMarkedBy: 'Jane HR',
      preferredCandidateMarkedAt: '2026-12-01T10:00:00',
    });
    render(<RequisitionDetailPage />);

    await screen.findByText(/Zinhle Mthethwa is marked as the preferred candidate/);
    expect(screen.getByText('Strongest technical interview')).toBeInTheDocument();
    expect(screen.getByText(/Marked by Jane HR/)).toBeInTheDocument();
    expect(screen.getByText('View comparison')).toHaveAttribute('href', '/requisitions/req-1/compare');
  });

  it('clears the decision and refetches', async () => {
    stub({
      preferredApplicationId: 'app-1',
      preferredCandidateJustification: 'Strongest technical interview',
      preferredCandidateMarkedBy: 'Jane HR',
      preferredCandidateMarkedAt: '2026-12-01T10:00:00',
    });
    render(<RequisitionDetailPage />);

    await screen.findByText(/is marked as the preferred candidate/);
    fireEvent.click(screen.getByText('Clear decision'));

    await waitFor(() => expect(mockApiFetch).toHaveBeenCalledWith(
      '/api/requisitions/req-1/candidate-comparison/preferred-candidate',
      expect.objectContaining({ method: 'DELETE' }),
    ));
    await waitFor(() => expect(mockToast).toHaveBeenCalledWith('Preferred-candidate decision cleared', 'success'));
  });

  it('falls back to "Candidate" if the application lookup fails', async () => {
    stub({
      preferredApplicationId: 'app-1',
      preferredCandidateJustification: 'Strongest technical interview',
    }, null);
    render(<RequisitionDetailPage />);

    await screen.findByText(/Candidate is marked as the preferred candidate/);
  });
});
