import React from 'react';
import { render, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import ShortlistingPanel from '../ShortlistingPanel';
import type { ShortlistScore, ShortlistingSummary } from '@/types/shortlisting';

const mockPush = jest.fn();
jest.mock('next/navigation', () => ({
  useRouter: () => ({ push: mockPush }),
}));

const mockToast = jest.fn();
jest.mock('@/components/Toast', () => ({
  useToast: () => ({ toast: mockToast }),
}));

let mockRole = 'HIRING_MANAGER';
jest.mock('@/contexts/AuthContext', () => ({
  useAuth: () => ({ user: { role: mockRole } }),
}));

const getSummary = jest.fn();
const calculateScores = jest.fn();
const recordApproval = jest.fn();
jest.mock('@/services/shortlistingService', () => ({
  shortlistingService: {
    getSummary: (...args: unknown[]) => getSummary(...args),
    calculateScores: (...args: unknown[]) => calculateScores(...args),
    autoShortlist: jest.fn(),
    overrideDecision: jest.fn(),
    recordApproval: (...args: unknown[]) => recordApproval(...args),
  },
}));

const summary: ShortlistingSummary = {
  totalCandidates: 1,
  shortlisted: 1,
  notShortlisted: 0,
  averageScore: 72,
  highestScore: 72,
  lowestScore: 72,
};

function scoreWith(overrides: Partial<ShortlistScore> = {}): ShortlistScore {
  return {
    id: 'score-1',
    application: {
      id: 'app-1',
      applicant: { id: 'a1', name: 'Thandi', surname: 'Nkosi', email: 't@example.co.za' },
      status: 'SCREENING',
      jobTitle: 'Investment Analyst',
      jobPostingId: 'posting-1',
      submittedAt: '2026-12-01T00:00:00',
      rating: null,
    },
    totalScore: 72,
    skillsMatchScore: 70,
    experienceScore: 70,
    educationScore: 70,
    screeningScore: 70,
    keywordMatchScore: 70,
    scoreBreakdown: null,
    isShortlisted: true,
    manuallyOverridden: false,
    overrideReason: null,
    approvalStatus: 'PENDING_APPROVAL',
    approvedBy: null,
    approvedAt: null,
    createdAt: '2026-12-01T00:00:00',
    ...overrides,
  };
}

describe('ShortlistingPanel — Hiring Manager approval', () => {
  beforeEach(() => {
    jest.clearAllMocks();
    mockRole = 'HIRING_MANAGER';
    getSummary.mockResolvedValue(summary);
    calculateScores.mockResolvedValue([scoreWith()]);
  });

  it('a Hiring Manager sees Approve/Reject on a shortlist still pending their sign-off', async () => {
    render(<ShortlistingPanel jobPostingId="job-1" currentUserId="hm-1" />);

    expect(await screen.findByRole('button', { name: /approve/i })).toBeInTheDocument();
    expect(screen.getByRole('button', { name: /reject/i })).toBeInTheDocument();
    expect(screen.getByText(/pending hm approval/i)).toBeInTheDocument();
  });

  it('approving calls recordApproval with approved: true, no reason required', async () => {
    recordApproval.mockResolvedValue(scoreWith({ approvalStatus: 'APPROVED', approvedBy: 'hm-1' }));
    const user = userEvent.setup();
    render(<ShortlistingPanel jobPostingId="job-1" currentUserId="hm-1" />);

    await user.click(await screen.findByRole('button', { name: /approve/i }));

    await waitFor(() => {
      expect(recordApproval).toHaveBeenCalledWith('score-1', { approved: true });
    });
  });

  it('rejecting requires a reason and is disabled until one is entered', async () => {
    const user = userEvent.setup();
    render(<ShortlistingPanel jobPostingId="job-1" currentUserId="hm-1" />);

    await user.click(await screen.findByRole('button', { name: /reject/i }));

    const dialog = screen.getByRole('dialog');
    const confirmButton = within(dialog).getByRole('button', { name: /^reject$/i });
    expect(confirmButton).toBeDisabled();

    await user.type(within(dialog).getByLabelText(/reason/i), 'Not aligned with the brief');
    expect(confirmButton).toBeEnabled();

    recordApproval.mockResolvedValue(scoreWith({ approvalStatus: 'REJECTED', isShortlisted: false }));
    await user.click(confirmButton);

    await waitFor(() => {
      expect(recordApproval).toHaveBeenCalledWith('score-1', {
        approved: false,
        reason: 'Not aligned with the brief',
      });
    });
  });

  it('a Recruiter never sees Approve/Reject, even on a pending shortlist', async () => {
    mockRole = 'RECRUITER';
    render(<ShortlistingPanel jobPostingId="job-1" currentUserId="recruiter-1" />);

    await screen.findByText(/pending hm approval/i);
    expect(screen.queryByRole('button', { name: /approve/i })).not.toBeInTheDocument();
    expect(screen.queryByRole('button', { name: /reject/i })).not.toBeInTheDocument();
  });

  it('an already-approved shortlist shows no pending badge and no approve/reject buttons', async () => {
    calculateScores.mockResolvedValue([scoreWith({ approvalStatus: 'APPROVED', approvedBy: 'hm-1' })]);
    render(<ShortlistingPanel jobPostingId="job-1" currentUserId="hm-1" />);

    await screen.findByText('Thandi Nkosi');
    expect(screen.queryByText(/pending hm approval/i)).not.toBeInTheDocument();
    expect(screen.queryByRole('button', { name: /approve/i })).not.toBeInTheDocument();
  });

  it('the "Shortlisted only" filter hides candidates not on the shortlist', async () => {
    calculateScores.mockResolvedValue([
      scoreWith({ id: 'score-1', isShortlisted: true, approvalStatus: 'APPROVED' }),
      scoreWith({
        id: 'score-2',
        isShortlisted: false,
        approvalStatus: null,
        application: {
          id: 'app-2',
          applicant: { id: 'a2', name: 'Sipho', surname: 'Dube', email: 's@example.co.za' },
          status: 'SCREENING',
          jobTitle: 'Investment Analyst',
          jobPostingId: 'posting-1',
          submittedAt: '2026-12-01T00:00:00',
          rating: null,
        },
      }),
    ]);
    const user = userEvent.setup();
    render(<ShortlistingPanel jobPostingId="job-1" currentUserId="hm-1" />);

    await screen.findByText('Thandi Nkosi');
    expect(screen.getByText('Sipho Dube')).toBeInTheDocument();

    await user.click(screen.getByRole('checkbox', { name: /shortlisted only/i }));

    expect(screen.getByText('Thandi Nkosi')).toBeInTheDocument();
    expect(screen.queryByText('Sipho Dube')).not.toBeInTheDocument();
  });

  it('expanding a candidate exposes links to their application and their applicant record', async () => {
    const user = userEvent.setup();
    render(<ShortlistingPanel jobPostingId="job-1" currentUserId="hm-1" />);

    await user.click(await screen.findByRole('button', { name: /expand details/i }));

    await user.click(screen.getByRole('button', { name: /^view application$/i }));
    expect(mockPush).toHaveBeenCalledWith('/applications/app-1');

    await user.click(screen.getByRole('button', { name: /view applicant details/i }));
    expect(mockPush).toHaveBeenCalledWith('/applicants?applicantId=a1');
  });
});
