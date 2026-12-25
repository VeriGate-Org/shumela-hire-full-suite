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
      // Overlaps one of AiInterviewQuestionGenerator's own categories — PHONE/VIDEO deliberately
      // don't, so the default-mapping test can tell "no plausible mapping" apart from "mapped".
      { value: 'TECHNICAL', label: 'Technical', isRemote: true, requiresLocation: false },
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

// AiAssistPanel's FeatureGate would otherwise need a FeatureGateProvider in the tree just to stay
// collapsed. The generator stub exposes jobTitle/initialInterviewType so register #106's pre-fill
// can be asserted, and calls onApply with a fixed question so the real wiring (apply into the
// selected set, or create one first when nothing is selected yet) can be exercised.
jest.mock('@/components/ai/AiAssistPanel', () => ({
  __esModule: true,
  default: ({ children }: { children: React.ReactNode }) => <div>{children}</div>,
}));
jest.mock('@/components/ai/AiInterviewQuestionGenerator', () => ({
  __esModule: true,
  default: ({ jobTitle, initialInterviewType, onApply }: { jobTitle?: string; initialInterviewType?: string; onApply: (questions: unknown[]) => void }) => (
    <div>
      <div>AI job title: {jobTitle || '(none)'}</div>
      <div>AI interview type: {initialInterviewType || '(default)'}</div>
      <button
        type="button"
        onClick={() => onApply([{ question: 'Explain dependency injection', category: 'TECHNICAL', expectedAnswer: '', difficulty: 'SENIOR' }])}
      >
        Apply AI Questions
      </button>
    </div>
  ),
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

const CREATED_SET = { id: 'set-new-1', title: 'AI-generated set', questions: [], isActive: true };

beforeEach(() => {
  jest.clearAllMocks();
  mockApiFetch.mockImplementation((url: string, init?: RequestInit) => {
    if (url.startsWith('/api/applications?')) return ok({ content: APPLICATIONS });
    if (url === '/api/auth/interviewers') return ok(INTERVIEWERS);
    if (url.startsWith('/api/interviews/calendar/')) return ok([]);
    if (url.includes('/panel')) return ok([]);
    if (url === '/api/interview-question-sets/generic') return ok(GENERIC_QUESTION_SETS);
    if (url === '/api/interview-question-sets/requisition/req-1') return ok(REQUISITION_QUESTION_SETS);
    if (init?.method === 'POST' && url.startsWith('/api/interview-question-sets?')) return ok(CREATED_SET);
    if (init?.method === 'POST' && url.endsWith('/import-ai-suggestions')) return Promise.resolve({ ok: true });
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

/**
 * Register #106: "AI Interview Questions" used to sit at the bottom of the whole Interviews list,
 * generating into a set picked from its own disconnected dropdown — unrelated to anything on that
 * page. It now lives in this step instead, pre-filled from the candidate already picked in step
 * one, and applies straight into whichever set this step's own picker already has selected.
 */
describe('InterviewScheduler — AI question generation in the Setup step', () => {
  async function reachSetupStep(user: ReturnType<typeof userEvent.setup>) {
    render(<InterviewScheduler onSuccess={jest.fn()} />);
    await user.click(await screen.findByText('Legal Advisor'));
    await user.click(await screen.findByText('Sipho Mthembu'));
    await user.click(screen.getByRole('button', { name: 'Next' }));
    await screen.findByText(/Schedule a/);
  }

  it("pre-fills Job Title from the candidate, and only defaults Interview Type when it maps", async () => {
    const user = userEvent.setup();
    await reachSetupStep(user);

    expect(screen.getByText('AI job title: Legal Advisor')).toBeInTheDocument();
    // Setup's own Interview Type starts on PHONE, which names no AI category — left at its default.
    expect(screen.getByText('AI interview type: (default)')).toBeInTheDocument();

    await user.selectOptions(screen.getByLabelText('Interview Type'), 'TECHNICAL');
    expect(screen.getByText('AI interview type: TECHNICAL')).toBeInTheDocument();
  });

  it('applies generated questions straight into the set already selected above', async () => {
    const user = userEvent.setup();
    await reachSetupStep(user);

    await user.selectOptions(await screen.findByLabelText('Question Set'), 'set-req-1');
    await user.click(screen.getByRole('button', { name: 'Apply AI Questions' }));

    await waitFor(() => expect(mockToast).toHaveBeenCalledWith(expect.stringContaining('Added'), 'success'));
    const importCall = mockApiFetch.mock.calls.find(([url]) => url === '/api/interview-question-sets/set-req-1/import-ai-suggestions');
    expect(importCall).toBeDefined();
    expect(JSON.parse((importCall![1] as RequestInit).body as string)).toMatchObject([{ question: 'Explain dependency injection' }]);
  });

  it('creates a new set scoped to the requisition and applies into it when nothing is selected yet', async () => {
    const user = userEvent.setup();
    await reachSetupStep(user);

    // Nothing selected in the Question Set picker — the new-set name field is what shows instead.
    await user.type(screen.getByPlaceholderText('Name a new question set to generate into'), 'Legal Advisor AI Set');
    await user.click(screen.getByRole('button', { name: 'Apply AI Questions' }));

    await waitFor(() => {
      const createCall = mockApiFetch.mock.calls.find(
        ([url, options]) => /^\/api\/interview-question-sets\?/.test(url) && (options as RequestInit)?.method === 'POST',
      );
      expect(createCall).toBeDefined();
      const params = new URLSearchParams(createCall![0].split('?')[1]);
      expect(params.get('title')).toBe('Legal Advisor AI Set');
      expect(params.get('createdBy')).toBe('actor-1');
      expect(params.get('requisitionId')).toBe('req-1');
    });

    const importCall = await waitFor(() => {
      const call = mockApiFetch.mock.calls.find(([url]) => url === '/api/interview-question-sets/set-new-1/import-ai-suggestions');
      expect(call).toBeDefined();
      return call!;
    });
    expect(JSON.parse((importCall[1] as RequestInit).body as string)).toMatchObject([{ question: 'Explain dependency injection' }]);

    // The newly created set is now selected, same as a manual pick would leave it.
    expect(await screen.findByLabelText('Question Set')).toHaveValue('set-new-1');
  });
});
