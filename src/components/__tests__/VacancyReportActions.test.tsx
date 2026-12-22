import React from 'react';
import { render, screen } from '@testing-library/react';
import VacancyReportActions from '../VacancyReportActions';

jest.mock('@/components/Toast', () => ({
  useToast: () => ({ toast: jest.fn() }),
}));

const mockUseAuth = jest.fn();
jest.mock('@/contexts/AuthContext', () => ({
  useAuth: () => mockUseAuth(),
}));

/**
 * Vacancy Summary / Response Handling / Shortlist Pack / Demographics each have different
 * @PreAuthorize roles on VacancyReportController. A button visible to a role the backend would
 * refuse is a silent click-then-403 — reg: "screens should hide what it would refuse."
 */
describe('VacancyReportActions — buttons match VacancyReportController roles exactly', () => {
  it('RECRUITER sees Summary/Shortlist/Response Handling but not Demographics', () => {
    mockUseAuth.mockReturnValue({ user: { role: 'RECRUITER' } });
    render(<VacancyReportActions jobId="job-1" />);

    expect(screen.getByRole('button', { name: /vacancy summary/i })).toBeInTheDocument();
    expect(screen.getByRole('button', { name: /shortlist pack/i })).toBeInTheDocument();
    expect(screen.getByRole('button', { name: /response handling/i })).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: /demographics/i })).not.toBeInTheDocument();
  });

  it('HIRING_MANAGER sees only Shortlist Pack — Summary and Response Handling would 403', () => {
    mockUseAuth.mockReturnValue({ user: { role: 'HIRING_MANAGER' } });
    render(<VacancyReportActions jobId="job-1" />);

    expect(screen.queryByRole('button', { name: /vacancy summary/i })).not.toBeInTheDocument();
    expect(screen.getByRole('button', { name: /shortlist pack/i })).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: /response handling/i })).not.toBeInTheDocument();
    expect(screen.queryByRole('button', { name: /demographics/i })).not.toBeInTheDocument();
  });

  it('HR_MANAGER sees all four', () => {
    mockUseAuth.mockReturnValue({ user: { role: 'HR_MANAGER' } });
    render(<VacancyReportActions jobId="job-1" />);

    expect(screen.getByRole('button', { name: /vacancy summary/i })).toBeInTheDocument();
    expect(screen.getByRole('button', { name: /shortlist pack/i })).toBeInTheDocument();
    expect(screen.getByRole('button', { name: /response handling/i })).toBeInTheDocument();
    expect(screen.getByRole('button', { name: /demographics/i })).toBeInTheDocument();
  });

  it('an unrecognised or missing role sees none of the four', () => {
    mockUseAuth.mockReturnValue({ user: undefined });
    render(<VacancyReportActions jobId="job-1" />);

    expect(screen.queryByRole('button', { name: /vacancy summary/i })).not.toBeInTheDocument();
    expect(screen.queryByRole('button', { name: /shortlist pack/i })).not.toBeInTheDocument();
    expect(screen.queryByRole('button', { name: /response handling/i })).not.toBeInTheDocument();
    expect(screen.queryByRole('button', { name: /demographics/i })).not.toBeInTheDocument();
  });
});
