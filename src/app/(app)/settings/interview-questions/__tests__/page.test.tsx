import React from 'react';
import { render, screen, waitFor } from '@testing-library/react';
import InterviewQuestionsPage from '../page';

/**
 * This page's own role check previously left RECRUITER out — ADMIN/HR_MANAGER/HR_ADMINISTRATOR
 * only — even though InterviewQuestionBankController's write endpoints (createSet/addQuestion/
 * removeQuestion/importAiSuggestions) already admit RECRUITER, and the "AI Interview Questions"
 * panel on /interviews already lets a Recruiter write to the same sets. A Recruiter opening this
 * page directly was silently redirected to /dashboard.
 */

const mockReplace = jest.fn();
jest.mock('next/navigation', () => ({
  useRouter: () => ({ replace: mockReplace }),
}));

let currentRole = 'RECRUITER';
jest.mock('@/contexts/SecurityContext', () => ({
  useSecurity: () => ({ hasRole: (role: string) => role === currentRole, isLoading: false }),
}));

jest.mock('@/contexts/AuthContext', () => ({
  useAuth: () => ({ user: { id: 'u1', role: currentRole } }),
}));

jest.mock('@/services/interviewQuestionBankService', () => ({
  interviewQuestionBankService: {
    getGenericSets: () => Promise.resolve([{ id: 'set-1', title: 'Technical Interviews', questions: [], isActive: true }]),
  },
}));

beforeEach(() => {
  mockReplace.mockClear();
});

describe('Interview question bank settings page — role access', () => {
  it('admits RECRUITER, matching the backend write endpoints, instead of redirecting away', async () => {
    currentRole = 'RECRUITER';
    render(<InterviewQuestionsPage />);

    // "Technical Interviews" appears twice (the set picker and the selected set's own heading),
    // so this waits on unique copy confirming the set actually loaded and rendered.
    await screen.findByText('No questions yet.');
    expect(mockReplace).not.toHaveBeenCalled();
  });

  it('still redirects away a role with no business here', async () => {
    currentRole = 'EMPLOYEE';
    render(<InterviewQuestionsPage />);

    await waitFor(() => expect(mockReplace).toHaveBeenCalledWith('/dashboard'));
  });
});
