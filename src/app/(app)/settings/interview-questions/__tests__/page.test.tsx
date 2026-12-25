import React from 'react';
import { render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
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

jest.mock('@/components/Toast', () => ({
  useToast: () => ({ toast: jest.fn() }),
}));

// AiAssistPanel's FeatureGate would otherwise need a FeatureGateProvider in the tree just to stay
// collapsed, and it isn't under test here — just renders children directly.
jest.mock('@/components/ai/AiAssistPanel', () => ({
  __esModule: true,
  default: ({ children }: { children: React.ReactNode }) => <div>{children}</div>,
}));
// A clickable stub standing in for the real generator's UI, so the page's own onApply wiring
// (register #106 — applies straight into whichever set is selected, no separate dropdown) can be
// exercised without reaching into AI generation itself.
jest.mock('@/components/ai/AiInterviewQuestionGenerator', () => ({
  __esModule: true,
  default: ({ onApply }: { onApply: (questions: unknown[]) => void }) => (
    <button
      type="button"
      onClick={() => onApply([{ question: 'What is dependency injection?', category: 'TECHNICAL', expectedAnswer: '', difficulty: 'SENIOR' }])}
    >
      Apply AI Questions
    </button>
  ),
}));

const mockImportFromAi = jest.fn().mockResolvedValue(true);
jest.mock('@/services/interviewQuestionBankService', () => ({
  interviewQuestionBankService: {
    getGenericSets: () => Promise.resolve([{ id: 'set-1', title: 'Technical Interviews', questions: [], isActive: true }]),
    importFromAi: (...args: unknown[]) => mockImportFromAi(...args),
  },
}));

beforeEach(() => {
  mockReplace.mockClear();
  mockImportFromAi.mockClear();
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

describe('register #106 — AI generation applies into the selected set', () => {
  it('imports generated questions straight into the set selected on the left', async () => {
    currentRole = 'ADMIN';
    const user = userEvent.setup();
    render(<InterviewQuestionsPage />);

    await screen.findByText('No questions yet.');
    await user.click(screen.getByRole('button', { name: 'Apply AI Questions' }));

    await waitFor(() => expect(mockImportFromAi).toHaveBeenCalledWith(
      'set-1',
      [{ question: 'What is dependency injection?', category: 'TECHNICAL', expectedAnswer: '', difficulty: 'SENIOR' }],
    ));
  });
});
