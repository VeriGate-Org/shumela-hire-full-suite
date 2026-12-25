/**
 * An interview scored via the structured InterviewScoreCapture flow (register #90) submits a
 * companion InterviewFeedback row with no communicationSkills/technicalSkills/culturalFit set —
 * those only ever come from the legacy InterviewFeedbackForm. Averaging with `|| 0` would count
 * every such submission as a real zero and silently drag down a genuinely-scored legacy round;
 * the real per-question scores also lived nowhere recruiters/HR could see them at all. These
 * confirm both are fixed: the legacy average only counts legacy-populated submissions, and the
 * real structured scores render both in the cross-round summary and on their own interview.
 */
import React from 'react';
import { render, screen, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import InterviewSummaryPanel from '@/components/InterviewSummaryPanel';

const mockApiFetch = jest.fn();
const mockGetSectionAverages = jest.fn();

jest.mock('@/lib/api-fetch', () => ({
  apiFetch: (...args: unknown[]) => mockApiFetch(...args),
}));

jest.mock('@/contexts/AuthContext', () => ({
  useAuth: () => ({ user: { id: 'u1', role: 'RECRUITER' } }),
}));

jest.mock('@/components/Toast', () => ({
  useToast: () => ({ toast: jest.fn() }),
}));

jest.mock('@/services/interviewScoringService', () => ({
  interviewScoringService: {
    getSectionAverages: (...args: unknown[]) => mockGetSectionAverages(...args),
  },
}));

jest.mock('@/services/interviewQuestionBankService', () => ({
  interviewQuestionBankService: {
    getGenericSets: () => Promise.resolve([{ id: 'set-1', title: 'Generic Technical Set', questions: [] }]),
    getSet: () => Promise.resolve(null),
  },
}));

const mockDownloadInterviewReportPdf = jest.fn().mockResolvedValue(undefined);
jest.mock('@/services/interviewReportService', () => ({
  interviewReportService: {
    downloadInterviewReportPdf: (...args: unknown[]) => mockDownloadInterviewReportPdf(...args),
  },
}));

function ok(body: unknown) {
  return Promise.resolve({ ok: true, json: () => Promise.resolve(body) });
}

const LEGACY_INTERVIEW = {
  id: 1,
  title: 'Screening',
  type: 'PHONE',
  round: 'SCREENING',
  status: 'COMPLETED',
  scheduledAt: '2026-12-01T09:00:00',
  durationMinutes: 30,
};

const STRUCTURED_INTERVIEW = {
  id: 2,
  title: 'Technical round',
  type: 'VIDEO',
  round: 'TECHNICAL',
  status: 'COMPLETED',
  scheduledAt: '2026-12-10T09:00:00',
  durationMinutes: 60,
  questionSetId: 'set-1',
};

const LEGACY_FEEDBACK = [{
  id: 10,
  submittedBy: 'u2',
  interviewerName: 'Jane Doe',
  feedback: 'Strong candidate',
  rating: 4,
  communicationSkills: 4,
  technicalSkills: 5,
  culturalFit: 3,
  recommendation: 'HIRE',
  submittedAt: '2026-12-01T10:00:00',
}];

const STRUCTURED_FEEDBACK = [{
  id: 11,
  submittedBy: 'u3',
  interviewerName: 'Tom Lee',
  feedback: 'Scored against the structured question set',
  recommendation: 'HIRE',
  submittedAt: '2026-12-10T11:00:00',
}];

const UNASSIGNED_INTERVIEW = {
  id: 3,
  title: 'Panel round',
  type: 'PANEL',
  round: 'FINAL',
  status: 'COMPLETED',
  scheduledAt: '2026-12-15T09:00:00',
  durationMinutes: 60,
};

const SECTION_AVERAGES = {
  TECHNICAL: { average: 4, scoredCount: 2, confidenceNote: 'averaged across 2 score(s)' },
  BEHAVIOURAL: { average: 3.5, scoredCount: 2, confidenceNote: 'averaged across 2 score(s)' },
};

beforeEach(() => {
  jest.clearAllMocks();
  mockApiFetch.mockImplementation((url: string) => {
    if (url === '/api/interviews/application/app-1') {
      return ok([LEGACY_INTERVIEW, STRUCTURED_INTERVIEW]);
    }
    if (url === '/api/interviews/application/app-2') {
      return ok([UNASSIGNED_INTERVIEW]);
    }
    if (url === '/api/interviews/1/feedbacks') return ok(LEGACY_FEEDBACK);
    if (url === '/api/interviews/2/feedbacks') return ok(STRUCTURED_FEEDBACK);
    if (url === '/api/interviews/3/feedbacks') return ok([]);
    return ok({});
  });
  mockGetSectionAverages.mockImplementation((interviewId: string) =>
    interviewId === '2' ? Promise.resolve(SECTION_AVERAGES) : Promise.resolve({}),
  );
});

describe('InterviewSummaryPanel — structured question scores', () => {
  it('keeps the legacy skill average from being diluted by a structured-only submission', async () => {
    render(<InterviewSummaryPanel applicationId="app-1" candidateName="Thandi" jobTitle="Legal Advisor" />);

    await screen.findByText('Feedback Summary Across Rounds');
    // Legacy interview's own communicationSkills is 4 — if the structured interview's
    // companion feedback (no communicationSkills at all) were counted as a 0, this would read 2.
    const commLabel = screen.getByText('Communication');
    const commRow = commLabel.closest('div') as HTMLElement;
    expect(within(commRow).getByText('4/5')).toBeInTheDocument();
  });

  it('shows the real structured scores in the cross-round summary', async () => {
    render(<InterviewSummaryPanel applicationId="app-1" candidateName="Thandi" jobTitle="Legal Advisor" />);

    const heading = await screen.findByText('Structured Question Scores');
    const section = heading.parentElement as HTMLElement;
    expect(within(section).getByText('Technical')).toBeInTheDocument();
    expect(within(section).getByText('Behavioural')).toBeInTheDocument();
    expect(within(section).getByText('3.5/5')).toBeInTheDocument();
  });

  it('shows the structured interview\'s own question scores once expanded', async () => {
    const user = userEvent.setup();
    render(<InterviewSummaryPanel applicationId="app-1" candidateName="Thandi" jobTitle="Legal Advisor" />);

    const row = await screen.findByText('Technical round');
    await user.click(row);

    const questionScores = await screen.findByText('Question Scores');
    const card = questionScores.closest('div')!.parentElement as HTMLElement;
    expect(within(card).getByText('4/5')).toBeInTheDocument();
    expect(within(card).getByText('3.5/5')).toBeInTheDocument();
  });

  it('register #99: never falls back to the retired star-slider form for an unassigned interview', async () => {
    const user = userEvent.setup();
    render(<InterviewSummaryPanel applicationId="app-2" candidateName="Thandi" jobTitle="Legal Advisor" />);

    const giveFeedback = await screen.findByText('Give Feedback');
    await user.click(giveFeedback);

    // The only interviewer-facing capture screen left is InterviewScoreCapture, which prompts to
    // assign a question set first rather than ever falling back to four generic star sliders.
    expect(await screen.findByText('Assign a question set before scoring')).toBeInTheDocument();
    expect(screen.queryByText(/Overall Rating/i)).not.toBeInTheDocument();
  });

  it('register #104: a "Download PDF" button downloads that specific interview\'s own report', async () => {
    const user = userEvent.setup();
    render(<InterviewSummaryPanel applicationId="app-1" candidateName="Thandi" jobTitle="Legal Advisor" />);

    const row = await screen.findByText('Technical round');
    await user.click(row);

    const downloadButton = await screen.findByText('Download PDF');
    await user.click(downloadButton);

    expect(mockDownloadInterviewReportPdf).toHaveBeenCalledWith('2');
  });

  it('register #104: no "Download PDF" button for an interview with no feedback or scores yet', async () => {
    const user = userEvent.setup();
    render(<InterviewSummaryPanel applicationId="app-2" candidateName="Thandi" jobTitle="Legal Advisor" />);

    const row = await screen.findByText('Panel round');
    await user.click(row);

    // Confirms the expanded detail actually rendered (so an absent button below means the gate
    // correctly excluded it, not that the row simply never expanded).
    await screen.findByText('Give Feedback');
    expect(screen.queryByText('Download PDF')).not.toBeInTheDocument();
  });
});
