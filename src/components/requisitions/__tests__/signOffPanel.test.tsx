import React from 'react';
import { render, screen, waitFor, fireEvent } from '@testing-library/react';
import SignOffPanel from '../SignOffPanel';

/**
 * Register #122's formal RECOMMENDED BY / SUPPORTED BY / APPROVED BY sign-off chain, mirroring the
 * real IDC appointment memo's sign-off block. Action buttons only render for whoever holds the
 * current pending stage's role (or ADMIN); starting is gated on a preferred candidate existing.
 */

let currentUser: { id: string; role: string } | null = { id: 'user-1', role: 'ADMIN' };
jest.mock('@/contexts/AuthContext', () => ({
  useAuth: () => ({ user: currentUser }),
}));

const mockToast = jest.fn();
jest.mock('@/components/Toast', () => ({
  useToast: () => ({ toast: mockToast }),
}));

const mockApiFetch = jest.fn();
jest.mock('@/lib/api-fetch', () => ({
  apiFetch: (...args: unknown[]) => mockApiFetch(...args),
  refusalMessage: async () => 'Refused',
}));

function ok(body: unknown) {
  return Promise.resolve({ ok: true, status: 200, json: () => Promise.resolve(body) });
}

const NOT_STARTED = {
  requisitionId: 'req-1',
  status: 'NOT_STARTED',
  stage: null,
  history: [],
  psychometricWarning: false,
  psychometricEvidence: null,
};

const PENDING_RECOMMENDED = {
  requisitionId: 'req-1',
  status: 'PENDING',
  stage: 'RECOMMENDED_BY',
  history: [],
  psychometricWarning: true,
  psychometricEvidence: null,
};

function stubGet(state: unknown, eligibleApprovers: unknown[] = []) {
  mockApiFetch.mockImplementation((url: string, init?: RequestInit) => {
    if (url === '/api/requisitions/req-1/sign-off' && (!init || init.method === undefined)) {
      return ok(state);
    }
    if (url === '/api/requisitions/req-1/sign-off/eligible-approvers') return ok(eligibleApprovers);
    if (url === '/api/requisitions/req-1/sign-off/start') return ok({});
    if (url === '/api/requisitions/req-1/sign-off/decide') return ok({});
    if (url === '/api/requisitions/req-1/sign-off/reassign') return ok({});
    return ok({});
  });
}

beforeEach(() => {
  mockApiFetch.mockReset();
  mockToast.mockReset();
  currentUser = { id: 'user-1', role: 'ADMIN' };
});

describe('SignOffPanel', () => {
  it('shows "Not started" and a Start sign-off button for a role allowed to start', async () => {
    stubGet(NOT_STARTED);
    render(<SignOffPanel requisitionId="req-1" hasPreferredCandidate={true} />);

    await screen.findByText('Not started');
    expect(screen.getByText('Start sign-off')).toBeEnabled();
  });

  it('disables Start sign-off when there is no preferred candidate yet', async () => {
    stubGet(NOT_STARTED);
    render(<SignOffPanel requisitionId="req-1" hasPreferredCandidate={false} />);

    await screen.findByText('Start sign-off');
    expect(screen.getByText('Start sign-off')).toBeDisabled();
  });

  it('starts the chain and refetches state', async () => {
    stubGet(NOT_STARTED);
    render(<SignOffPanel requisitionId="req-1" hasPreferredCandidate={true} />);

    await screen.findByText('Start sign-off');
    fireEvent.click(screen.getByText('Start sign-off'));

    await waitFor(() => expect(mockApiFetch).toHaveBeenCalledWith(
      '/api/requisitions/req-1/sign-off/start',
      expect.objectContaining({ method: 'POST' }),
    ));
    await waitFor(() => expect(mockToast).toHaveBeenCalledWith('Sign-off started', 'success'));
  });

  it('shows the psychometric warning and the Recommend/Reject actions for the Hiring Manager at the RECOMMENDED_BY stage', async () => {
    currentUser = { id: 'hm-1', role: 'HIRING_MANAGER' };
    stubGet(PENDING_RECOMMENDED);
    render(<SignOffPanel requisitionId="req-1" hasPreferredCandidate={true} />);

    await screen.findByText(/Awaiting Recommended by/);
    expect(screen.getByText(/requires a completed psychometric assessment/)).toBeInTheDocument();
    expect(screen.getByText('Recommend')).toBeInTheDocument();
    expect(screen.getByText('Reject')).toBeInTheDocument();
  });

  it('hides action buttons from a role that does not hold the current stage', async () => {
    currentUser = { id: 'hr-1', role: 'HR_MANAGER' };
    stubGet(PENDING_RECOMMENDED);
    render(<SignOffPanel requisitionId="req-1" hasPreferredCandidate={true} />);

    await screen.findByText(/Awaiting Recommended by/);
    expect(screen.queryByText('Recommend')).not.toBeInTheDocument();
  });

  it('posts the forward action for the stage-holding role', async () => {
    currentUser = { id: 'hm-1', role: 'HIRING_MANAGER' };
    stubGet(PENDING_RECOMMENDED);
    render(<SignOffPanel requisitionId="req-1" hasPreferredCandidate={true} />);

    await screen.findByText('Recommend');
    fireEvent.click(screen.getByText('Recommend'));

    await waitFor(() => expect(mockApiFetch).toHaveBeenCalledWith(
      '/api/requisitions/req-1/sign-off/decide',
      expect.objectContaining({ method: 'POST', body: JSON.stringify({ action: 'RECOMMEND', comment: null }) }),
    ));
  });

  it('requires a comment before confirming a reject', async () => {
    currentUser = { id: 'hm-1', role: 'HIRING_MANAGER' };
    stubGet(PENDING_RECOMMENDED);
    render(<SignOffPanel requisitionId="req-1" hasPreferredCandidate={true} />);

    await screen.findByText('Reject');
    fireEvent.click(screen.getByText('Reject'));

    const confirmButton = await screen.findByText('Confirm reject');
    expect(confirmButton).toBeDisabled();

    fireEvent.change(screen.getByPlaceholderText(/exceeds the approved band/), { target: { value: 'Not ready yet' } });
    expect(confirmButton).toBeEnabled();

    fireEvent.click(confirmButton);
    await waitFor(() => expect(mockApiFetch).toHaveBeenCalledWith(
      '/api/requisitions/req-1/sign-off/decide',
      expect.objectContaining({ method: 'POST', body: JSON.stringify({ action: 'REJECT', comment: 'Not ready yet' }) }),
    ));
  });

  it('renders history entries with actor, timestamp and comment', async () => {
    stubGet({
      ...NOT_STARTED,
      status: 'APPROVED',
      history: [
        { stage: 'RECOMMENDED_BY', action: 'RECOMMEND', actorUserId: 'hm-1', actorName: 'Thabo HM', timestamp: '2026-12-01T10:00:00', comment: 'Strong fit' },
      ],
    });
    render(<SignOffPanel requisitionId="req-1" hasPreferredCandidate={true} />);

    await screen.findByText('Fully approved');
    expect(screen.getByText(/Recommend at Recommended by/)).toBeInTheDocument();
    expect(screen.getByText(/Thabo HM/)).toBeInTheDocument();
    expect(screen.getByText('Strong fit')).toBeInTheDocument();
  });

  it('shows each stage\'s named assignee, and "Any <role>" when nobody is assigned', async () => {
    stubGet({
      ...PENDING_RECOMMENDED,
      recommendedBy: { userId: 'hm-1', name: 'Thabo HM' },
      supportedBy: null,
      approvedBy: null,
    });
    currentUser = { id: 'admin-1', role: 'ADMIN' };
    render(<SignOffPanel requisitionId="req-1" hasPreferredCandidate={true} />);

    await screen.findByText(/Awaiting Recommended by/);
    expect(screen.getByText('Thabo HM')).toBeInTheDocument();
    expect(screen.getByText('Any HR Manager')).toBeInTheDocument();
    expect(screen.getByText('Any Executive')).toBeInTheDocument();
  });

  it('denies action buttons to a same-role person who is not the named assignee', async () => {
    currentUser = { id: 'hm-2', role: 'HIRING_MANAGER' };
    stubGet({ ...PENDING_RECOMMENDED, recommendedBy: { userId: 'hm-1', name: 'Thabo HM' } });
    render(<SignOffPanel requisitionId="req-1" hasPreferredCandidate={true} />);

    await screen.findByText(/Awaiting Recommended by/);
    expect(screen.queryByText('Recommend')).not.toBeInTheDocument();
  });

  it('allows the named assignee to act even though they hold the stage role', async () => {
    currentUser = { id: 'hm-1', role: 'HIRING_MANAGER' };
    stubGet({ ...PENDING_RECOMMENDED, recommendedBy: { userId: 'hm-1', name: 'Thabo HM' } });
    render(<SignOffPanel requisitionId="req-1" hasPreferredCandidate={true} />);

    await screen.findByText(/Awaiting Recommended by/);
    expect(screen.getByText('Recommend')).toBeInTheDocument();
  });

  it('opens the reassign modal, fetches eligible approvers, and posts the reassignment', async () => {
    currentUser = { id: 'hm-1', role: 'HIRING_MANAGER' };
    stubGet(PENDING_RECOMMENDED, [{ id: 'hm-2', name: 'Other HM', role: 'Hiring Manager' }]);
    render(<SignOffPanel requisitionId="req-1" hasPreferredCandidate={true} />);

    await screen.findByText('Reassign…');
    fireEvent.click(screen.getByText('Reassign…'));

    await waitFor(() => expect(mockApiFetch).toHaveBeenCalledWith('/api/requisitions/req-1/sign-off/eligible-approvers'));
    const option = await screen.findByText('Other HM');
    fireEvent.click(option);
    fireEvent.click(screen.getByText('Reassign', { selector: 'button' }));

    await waitFor(() => expect(mockApiFetch).toHaveBeenCalledWith(
      '/api/requisitions/req-1/sign-off/reassign',
      expect.objectContaining({ method: 'POST', body: JSON.stringify({ newAssigneeId: 'hm-2', comment: null }) }),
    ));
  });
});
