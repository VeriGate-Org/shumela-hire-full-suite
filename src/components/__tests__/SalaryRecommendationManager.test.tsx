import React from 'react';
import { render, screen, waitFor } from '@testing-library/react';
import SalaryRecommendationManager from '../SalaryRecommendationManager';
import { SalaryRecommendationStatus } from '@/types/salaryRecommendation';

jest.mock('@/components/Toast', () => ({
  useToast: () => ({ toast: jest.fn() }),
}));

const mockUseAuth = jest.fn();
jest.mock('@/contexts/AuthContext', () => ({
  useAuth: () => mockUseAuth(),
}));

jest.mock('@/hooks/useDepartments', () => ({
  useDepartments: () => ({ departments: [], loading: false }),
}));

jest.mock('@/hooks/useLookups', () => ({
  usePositionLevels: () => ({ positionLevels: [], loading: false }),
}));

jest.mock('@/services/salaryRecommendationService', () => ({
  salaryRecommendationService: {
    getAll: jest.fn(),
    summary: jest.fn().mockResolvedValue(null),
  },
}));

import { salaryRecommendationService } from '@/services/salaryRecommendationService';

const pendingApprovalRecommendation = {
  id: 1,
  recommendationNumber: 'SR-001',
  status: SalaryRecommendationStatus.PENDING_APPROVAL,
  positionTitle: 'Senior Analyst',
  requestedBy: 'recruiter@example.com',
  requiresApproval: true,
};

/**
 * Approve/Reject/Return are narrowed to ADMIN/HR_MANAGER on SalaryRecommendationController —
 * narrower than the ADMIN/HR_MANAGER/RECRUITER/HIRING_MANAGER default the rest of this queue is
 * open to. A recruiter or hiring manager seeing these buttons gets a 403 on click.
 */
describe('SalaryRecommendationManager — Approve/Reject/Return match SalaryRecommendationController roles', () => {
  beforeEach(() => {
    (salaryRecommendationService.getAll as jest.Mock).mockResolvedValue([pendingApprovalRecommendation]);
  });

  it('RECRUITER does not see Approve or Reject on a pending-approval recommendation', async () => {
    mockUseAuth.mockReturnValue({ user: { role: 'RECRUITER' } });
    render(<SalaryRecommendationManager />);

    await waitFor(() => expect(screen.getByText('SR-001')).toBeInTheDocument());

    expect(screen.queryByRole('button', { name: /^approve$/i })).not.toBeInTheDocument();
    expect(screen.queryByRole('button', { name: /^reject$/i })).not.toBeInTheDocument();
  });

  it('HIRING_MANAGER does not see Approve or Reject either', async () => {
    mockUseAuth.mockReturnValue({ user: { role: 'HIRING_MANAGER' } });
    render(<SalaryRecommendationManager />);

    await waitFor(() => expect(screen.getByText('SR-001')).toBeInTheDocument());

    expect(screen.queryByRole('button', { name: /^approve$/i })).not.toBeInTheDocument();
    expect(screen.queryByRole('button', { name: /^reject$/i })).not.toBeInTheDocument();
  });

  it('HR_MANAGER sees Approve and Reject on a pending-approval recommendation', async () => {
    mockUseAuth.mockReturnValue({ user: { role: 'HR_MANAGER' } });
    render(<SalaryRecommendationManager />);

    await waitFor(() => expect(screen.getByText('SR-001')).toBeInTheDocument());

    expect(screen.getByRole('button', { name: /^approve$/i })).toBeInTheDocument();
    expect(screen.getByRole('button', { name: /^reject$/i })).toBeInTheDocument();
  });

  it('ADMIN sees Approve and Reject too', async () => {
    mockUseAuth.mockReturnValue({ user: { role: 'ADMIN' } });
    render(<SalaryRecommendationManager />);

    await waitFor(() => expect(screen.getByText('SR-001')).toBeInTheDocument());

    expect(screen.getByRole('button', { name: /^approve$/i })).toBeInTheDocument();
    expect(screen.getByRole('button', { name: /^reject$/i })).toBeInTheDocument();
  });
});
