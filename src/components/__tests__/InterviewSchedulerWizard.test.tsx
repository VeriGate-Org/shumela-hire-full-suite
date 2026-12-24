/**
 * No browser is available in this environment to click through the rebuilt 5-step wizard
 * (requisition-first Candidate picker, guided-sentence Setup, calendar+slot-grid Schedule,
 * candidate-preview Details, receipt-style Review), so this renders the real component in jsdom
 * and walks every step exactly as a user would — selecting a candidate from its requisition,
 * configuring the round/type/panel, picking a real day and slot off the calendar grid, filling
 * the type-specific detail field, and confirming the receipt shows what was actually chosen —
 * the closest substitute to a real browser walkthrough this environment can perform.
 */
import React from 'react';
import { render, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import InterviewScheduler from '@/components/InterviewScheduler';

const mockApiFetch = jest.fn();
const mockToast = jest.fn();

jest.mock('@/lib/api-fetch', () => ({
  apiFetch: (...args: unknown[]) => mockApiFetch(...args),
}));

jest.mock('@/contexts/AuthContext', () => ({
  useAuth: () => ({ user: { id: 'actor-1' } }),
}));

jest.mock('@/components/Toast', () => ({
  useToast: () => ({ toast: mockToast }),
}));

jest.mock('@/hooks/useLookups', () => ({
  useInterviewTypes: () => ({
    interviewTypes: [
      { value: 'PHONE', label: 'Phone Screening', isRemote: true, requiresLocation: false },
      { value: 'VIDEO', label: 'Video Interview', isRemote: true, requiresLocation: false },
    ],
    loading: false,
  }),
  useInterviewRounds: () => ({
    interviewRounds: [{ value: 'SCREENING', label: 'Screening Round', order: 1 }],
    loading: false,
  }),
}));

jest.mock('@/components/richtext/RichTextEditor', () => ({
  __esModule: true,
  default: ({ value, onChange, placeholder }: { value: string; onChange: (html: string) => void; placeholder?: string }) => (
    <textarea aria-label={placeholder} value={value} onChange={(e) => onChange(e.target.value)} />
  ),
}));

jest.mock('@/components/documents/DocumentLibraryPicker', () => ({
  __esModule: true,
  default: () => <div data-testid="document-library-picker" />,
}));

function ok(body: unknown) {
  return Promise.resolve({ ok: true, json: () => Promise.resolve(body) });
}

const APPLICATIONS = [
  {
    id: 'app-1',
    applicantId: 'applicant-1',
    applicantName: 'Sipho Mthembu',
    applicantEmail: 'sipho@example.com',
    jobAdId: 'job-1',
    jobTitle: 'Legal Advisor',
    department: 'Legal',
    status: 'SCREENING',
    canScheduleInterview: true,
    requisitionId: 'req-1',
  },
];

const INTERVIEWERS = [{ id: 'user-1', name: 'Regina Mokwatlo', role: 'HIRING_MANAGER' }];

const REQUISITION_QUESTION_SETS = [{ id: 'set-req-1', title: 'Legal Advisor Panel', questions: [], isActive: true }];
const GENERIC_QUESTION_SETS = [{ id: 'set-generic-1', title: 'Technical Interviews', questions: [], isActive: true }];

beforeEach(() => {
  jest.clearAllMocks();
  mockApiFetch.mockImplementation((url: string) => {
    if (url.startsWith('/api/applications?')) return ok({ content: APPLICATIONS });
    if (url === '/api/auth/interviewers') return ok(INTERVIEWERS);
    if (url.startsWith('/api/interviews/calendar/')) return ok([]);
    if (url.includes('/panel')) return ok([]);
    if (url === '/api/interview-question-sets/generic') return ok(GENERIC_QUESTION_SETS);
    if (url === '/api/interview-question-sets/requisition/req-1') return ok(REQUISITION_QUESTION_SETS);
    if (url.startsWith('/api/interviews?')) return ok({ id: 'interview-1' });
    return ok({});
  });
});

// Next month is always entirely in the future relative to "today" (whatever "today" is when this
// runs), so this never depends on where in the current month the test happens to execute, unlike
// picking a day in the current month — which isSlotFreeOfBusy/dayIsSelectable would reject half
// the time depending on the calendar date.
function nextMonthFirstWeekday(): number {
  const now = new Date();
  const next = new Date(now.getFullYear(), now.getMonth() + 1, 1);
  for (let d = 1; d <= 7; d += 1) {
    const day = new Date(next.getFullYear(), next.getMonth(), d).getDay();
    if (day !== 0 && day !== 6) return d;
  }
  throw new Error('unreachable');
}

describe('InterviewScheduler — rebuilt 5-step wizard', () => {
  it('walks Candidate -> Setup -> Schedule -> Details -> Review with real selections carried through', async () => {
    const user = userEvent.setup();
    const onSuccess = jest.fn();
    render(<InterviewScheduler onSuccess={onSuccess} />);

    // Step 1 — Candidate: requisition-first picker (Option C), defaults to "By requisition".
    await user.click(await screen.findByText('Legal Advisor'));
    await user.click(await screen.findByText('Sipho Mthembu'));
    await user.click(screen.getByRole('button', { name: 'Next' }));

    // Step 2 — Setup: guided sentence with inline round/type selects and an interviewer picker.
    // The question-set picker is attached here, at scheduling time, rather than left for whoever
    // opens the interview to score it later — register #102.
    await screen.findByText(/Schedule a/);
    await user.selectOptions(screen.getByLabelText('Interview Type'), 'PHONE');
    await user.click(screen.getByText('Select interviewers...'));
    await user.click(await screen.findByText('Regina Mokwatlo'));
    await user.keyboard('{Escape}');
    const questionSetSelect = await screen.findByLabelText('Question Set');
    expect(within(questionSetSelect).getByText('Legal Advisor Panel')).toBeInTheDocument();
    expect(within(questionSetSelect).getByText('Technical Interviews')).toBeInTheDocument();
    await user.selectOptions(questionSetSelect, 'set-req-1');
    await waitFor(() => expect(screen.getByRole('button', { name: 'Next' })).toBeEnabled());
    await user.click(screen.getByRole('button', { name: 'Next' }));

    // Step 3 — Schedule: calendar + slot grid (Option A). Move to a month that's fully in the
    // future, pick a real weekday, then pick its first listed (and therefore free) slot.
    await screen.findByText('Date and Time');
    await user.click(screen.getByRole('button', { name: 'Next month' }));
    const dayButton = await screen.findByRole('button', { name: String(nextMonthFirstWeekday()) });
    await user.click(dayButton);
    const firstSlotTime = await waitFor(() => {
      const buttons = screen.getAllByRole('button').filter((b) => /^\d{2}:\d{2}/.test(b.textContent || ''));
      const free = buttons.find((b) => !b.hasAttribute('disabled'));
      if (!free) throw new Error('no free slot yet');
      return free;
    });
    await user.click(firstSlotTime);
    await waitFor(() => expect(screen.getByRole('button', { name: 'Next' })).toBeEnabled());
    await user.click(screen.getByRole('button', { name: 'Next' }));

    // Step 4 — Details: candidate-preview split pane (Option C). Type is PHONE, so the phone
    // number field is required, and the live preview should reflect it as soon as it's typed.
    await screen.findByText('Interview Details');
    await user.type(screen.getByLabelText('Phone Number *'), '+27 11 123 4567');
    await waitFor(() => expect(screen.getByText('What Sipho will see')).toBeInTheDocument());
    await waitFor(() => expect(screen.getByText('+27 11 123 4567')).toBeInTheDocument());
    await waitFor(() => expect(screen.getByRole('button', { name: 'Next' })).toBeEnabled());
    await user.click(screen.getByRole('button', { name: 'Next' }));

    // Step 5 — Review: single receipt-style document carrying every prior selection.
    await screen.findByText('Interview confirmation');
    expect(screen.getAllByText('Sipho Mthembu — Legal Advisor').length).toBeGreaterThan(0);
    expect(
      screen.getByText((_, el) => el?.textContent === 'Screening Round · Phone Screening'),
    ).toBeInTheDocument();
    expect(screen.getByText('Regina Mokwatlo')).toBeInTheDocument();
    expect(screen.getByText('+27 11 123 4567')).toBeInTheDocument();

    await user.click(screen.getByRole('button', { name: 'Schedule Interview' }));

    await waitFor(() => expect(onSuccess).toHaveBeenCalledWith(expect.objectContaining({ id: 'interview-1' })));
    const createCall = mockApiFetch.mock.calls.find(
      ([url, options]) => /^\/api\/interviews\?createdBy=/.test(url) && options?.method === 'POST',
    );
    expect(createCall).toBeDefined();
    expect(JSON.parse(createCall![1].body)).toMatchObject({ questionSetId: 'set-req-1' });
  });
});
