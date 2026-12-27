/**
 * Arthur hit `{"error":"Required request parameter 'startedBy' for method parameter type String
 * is not present"}` clicking "Start" on a real interview. Root cause: `doAction` sent every
 * action's params as a JSON body, but `/start`, `/complete`, `/cancel` and `/reschedule` are all
 * plain `@RequestParam` endpoints on the backend — none of them read a body at all, so the actor
 * id (`startedBy`/`completedBy`/`cancelledBy`/`rescheduledBy`) was never sent and `reschedule`'s
 * own body used the wrong field name (`scheduledAt` instead of `newScheduledAt`). Also: the Start
 * button rendered for an interview 4 days out — `Interview.canBeStarted()` (15 min before to 30
 * min after the slot) is the backend's actual gate, and the button ignored it entirely.
 */
import React from 'react';
import { render, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import InterviewSummaryPanel from '@/components/InterviewSummaryPanel';

const mockApiFetch = jest.fn();
jest.mock('@/lib/api-fetch', () => ({
  apiFetch: (...args: unknown[]) => mockApiFetch(...args),
}));

jest.mock('@/contexts/AuthContext', () => ({
  useAuth: () => ({ user: { id: 'user-42', role: 'RECRUITER' } }),
}));

jest.mock('@/components/Toast', () => ({
  useToast: () => ({ toast: jest.fn() }),
}));

jest.mock('@/services/interviewScoringService', () => ({
  interviewScoringService: { getSectionAverages: () => Promise.resolve({}) },
}));

jest.mock('@/services/interviewQuestionBankService', () => ({
  interviewQuestionBankService: { getGenericSets: () => Promise.resolve([]), getSet: () => Promise.resolve(null) },
}));

jest.mock('@/services/interviewReportService', () => ({
  interviewReportService: { downloadInterviewReportPdf: () => Promise.resolve(undefined) },
}));

function ok(body: unknown) {
  return Promise.resolve({ ok: true, json: () => Promise.resolve(body) });
}

const STARTABLE_NOW = {
  id: 1,
  title: 'Second Interview',
  type: 'VIDEO',
  round: 'SECOND',
  status: 'SCHEDULED',
  scheduledAt: '2026-12-26T09:00:00',
  durationMinutes: 60,
  canBeStarted: true,
};

const MISSED_SLOT = {
  id: 5,
  title: 'Panel round',
  type: 'PANEL',
  round: 'PANEL',
  status: 'SCHEDULED',
  scheduledAt: '2026-12-26T09:00:00',
  durationMinutes: 60,
  // The backend's own gate. Yesterday's slot, still awaiting attendance.
  canBeMarkedNoShow: true,
};

const MARKED_NO_SHOW = {
  id: 6,
  title: 'Panel round',
  type: 'PANEL',
  round: 'PANEL',
  status: 'NO_SHOW',
  scheduledAt: '2026-12-26T09:00:00',
  durationMinutes: 60,
};

const SCHEDULED_FAR_OUT = {
  id: 2,
  title: 'Second Interview',
  type: 'VIDEO',
  round: 'SECOND',
  status: 'SCHEDULED',
  scheduledAt: '2026-12-31T10:30:00',
  durationMinutes: 60,
  canBeStarted: false,
};

const IN_PROGRESS = {
  id: 3,
  title: 'Technical round',
  type: 'VIDEO',
  round: 'TECHNICAL',
  status: 'IN_PROGRESS',
  scheduledAt: '2026-12-26T09:00:00',
  durationMinutes: 60,
};

const SCHEDULED_ACTIVE = {
  id: 4,
  title: 'Panel round',
  type: 'PANEL',
  round: 'FINAL',
  status: 'SCHEDULED',
  scheduledAt: '2026-12-31T10:30:00',
  durationMinutes: 60,
  canBeStarted: false,
};

beforeEach(() => {
  mockApiFetch.mockReset();
});

function stub(interviews: unknown[]) {
  mockApiFetch.mockImplementation((url: string) => {
    if (url === '/api/interviews/application/app-1') return ok(interviews);
    if (url.includes('/feedbacks')) return ok([]);
    if (url.startsWith('/api/interviews/') && url.includes('/start')) return ok({});
    if (url.startsWith('/api/interviews/') && url.includes('/complete')) return ok({});
    return ok({});
  });
}

describe('InterviewSummaryPanel — start/complete actions', () => {
  it('does not show Start for an interview outside its start window', async () => {
    stub([SCHEDULED_FAR_OUT]);
    render(<InterviewSummaryPanel applicationId="app-1" candidateName="Thandi" jobTitle="HR Business Partner" />);

    await screen.findByText('Second Interview');
    expect(screen.queryByTitle('Start Interview')).not.toBeInTheDocument();
  });

  it('shows Start for an interview within its start window, and sends startedBy as a query param', async () => {
    stub([STARTABLE_NOW]);
    const user = userEvent.setup();
    render(<InterviewSummaryPanel applicationId="app-1" candidateName="Thandi" jobTitle="HR Business Partner" />);

    const startButton = await screen.findByTitle('Start Interview');
    await user.click(startButton);

    await waitFor(() => expect(mockApiFetch).toHaveBeenCalledWith(
      '/api/interviews/1/start?startedBy=user-42',
      expect.objectContaining({ method: 'POST' }),
    ));
    // Never as a JSON body — /start is a plain @RequestParam endpoint, not @RequestBody.
    const call = mockApiFetch.mock.calls.find(([url]) => url.startsWith('/api/interviews/1/start'));
    expect(call?.[1]?.body).toBeUndefined();
  });

  it('sends completedBy as a query param when completing an in-progress interview', async () => {
    stub([IN_PROGRESS]);
    const user = userEvent.setup();
    render(<InterviewSummaryPanel applicationId="app-1" candidateName="Thandi" jobTitle="HR Business Partner" />);

    const completeButton = await screen.findByTitle('Complete Interview');
    await user.click(completeButton);

    await waitFor(() => expect(mockApiFetch).toHaveBeenCalledWith(
      '/api/interviews/3/complete?completedBy=user-42',
      expect.objectContaining({ method: 'POST' }),
    ));
  });

  it('sends cancel reason and cancelledBy as query params', async () => {
    stub([SCHEDULED_ACTIVE]);
    const user = userEvent.setup();
    render(<InterviewSummaryPanel applicationId="app-1" candidateName="Thandi" jobTitle="HR Business Partner" />);

    await user.click(await screen.findByText('Panel round'));
    await user.click(await screen.findByText('Cancel'));
    await user.type(screen.getByPlaceholderText(/Reason for cancellation/), 'Candidate withdrew');
    await user.click(screen.getByText('Confirm Cancel'));

    await waitFor(() => expect(mockApiFetch).toHaveBeenCalledWith(
      '/api/interviews/4/cancel?reason=Candidate+withdrew&cancelledBy=user-42',
      expect.objectContaining({ method: 'POST' }),
    ));
  });

  /**
   * Register #126: the cancel reason used to be `cancelReason || 'Cancelled'`.
   *
   * <p>A blank box therefore became a literal, which `InterviewService` persists as
   * `cancellationReason` and `notifyInterviewCancelled` sends to the candidate and every panellist
   * as the reason their interview was called off — a sentence nobody wrote, stated in IDC's name.
   */
  it('will not cancel until a reason is given', async () => {
    stub([SCHEDULED_ACTIVE]);
    const user = userEvent.setup();
    render(<InterviewSummaryPanel applicationId="app-1" candidateName="Thandi" jobTitle="HR Business Partner" />);

    await user.click(await screen.findByText('Panel round'));
    await user.click(await screen.findByText('Cancel'));

    expect(screen.getByText('Confirm Cancel')).toBeDisabled();

    // Whitespace is not a reason, and must not become 'Cancelled' either.
    await user.type(screen.getByPlaceholderText(/Reason for cancellation/), '   ');
    expect(screen.getByText('Confirm Cancel')).toBeDisabled();

    await user.type(screen.getByPlaceholderText(/Reason for cancellation/), 'Requisition withdrawn');
    expect(screen.getByText('Confirm Cancel')).toBeEnabled();
  });

  it('never sends the literal the blank box used to default to', async () => {
    stub([SCHEDULED_ACTIVE]);
    const user = userEvent.setup();
    render(<InterviewSummaryPanel applicationId="app-1" candidateName="Thandi" jobTitle="HR Business Partner" />);

    await user.click(await screen.findByText('Panel round'));
    await user.click(await screen.findByText('Cancel'));
    await user.type(screen.getByPlaceholderText(/Reason for cancellation/), 'Requisition withdrawn');
    await user.click(screen.getByText('Confirm Cancel'));

    await waitFor(() => {
      const cancelCall = mockApiFetch.mock.calls.find(
        ([path]) => typeof path === 'string' && path.includes('/cancel?'),
      );
      expect(cancelCall).toBeDefined();
      expect(String(cancelCall![0])).toContain('reason=Requisition+withdrawn');
      expect(String(cancelCall![0])).not.toContain('reason=Cancelled');
    });
  });

  it('sends the new time under newScheduledAt (not scheduledAt) plus rescheduledBy as query params', async () => {
    stub([SCHEDULED_ACTIVE]);
    const user = userEvent.setup();
    render(<InterviewSummaryPanel applicationId="app-1" candidateName="Thandi" jobTitle="HR Business Partner" />);

    await user.click(await screen.findByText('Panel round'));
    await user.click(await screen.findByText('Reschedule'));
    const [dateInput] = screen.getAllByDisplayValue('');
    await user.type(dateInput, '2027-01-05T14:00');
    // Register #126: a reason is now required here too. It used to default to the literal
    // 'Rescheduled', which reaches the candidate and the whole panel by email.
    await user.type(screen.getByPlaceholderText(/Reason for rescheduling/), 'Panel chair unavailable');
    await user.click(screen.getByText('Confirm Reschedule'));

    await waitFor(() => expect(mockApiFetch).toHaveBeenCalledWith(
      expect.stringMatching(/^\/api\/interviews\/4\/reschedule\?newScheduledAt=.*&rescheduledBy=user-42$/),
      expect.objectContaining({ method: 'POST' }),
    ));
  });

  it('will not reschedule until a reason is given', async () => {
    stub([SCHEDULED_ACTIVE]);
    const user = userEvent.setup();
    render(<InterviewSummaryPanel applicationId="app-1" candidateName="Thandi" jobTitle="HR Business Partner" />);

    await user.click(await screen.findByText('Panel round'));
    await user.click(await screen.findByText('Reschedule'));
    const [dateInput] = screen.getAllByDisplayValue('');
    await user.type(dateInput, '2027-01-05T14:00');

    // A date alone used to be enough, and the reason silently became 'Rescheduled'.
    expect(screen.getByText('Confirm Reschedule')).toBeDisabled();

    await user.type(screen.getByPlaceholderText(/Reason for rescheduling/), 'Panel chair unavailable');
    expect(screen.getByText('Confirm Reschedule')).toBeEnabled();
  });
});

/**
 * Register #131 — recording that a candidate did not attend.
 *
 * <p>Before this, a passed slot had no exit: past `endTime + 30min` the interview could no longer be
 * started (so never completed), and rescheduling needs the slot two hours out. The only ways out
 * were cancel and postpone — and since register #126, cancelling requires a reason and emails the
 * candidate and every panellist to say the interview "has been cancelled", which is false for
 * somebody who simply did not turn up.
 */
describe('InterviewSummaryPanel — the candidate did not attend', () => {
  it('offers the action only when the backend says the interview is eligible', async () => {
    stub([SCHEDULED_FAR_OUT]);
    render(<InterviewSummaryPanel applicationId="app-1" candidateName="Thandi" jobTitle="HR Business Partner" />);

    await screen.findByText('Second Interview');
    // An interview still in the future must not be declarable as a no-show.
    expect(screen.queryByText(/Didn.t attend/)).not.toBeInTheDocument();
  });

  it('shows the action once the slot has passed', async () => {
    stub([MISSED_SLOT]);
    render(<InterviewSummaryPanel applicationId="app-1" candidateName="Thandi" jobTitle="HR Business Partner" />);

    expect(await screen.findByText(/Didn.t attend/)).toBeInTheDocument();
  });

  it('asks before recording it, rather than firing on the click', async () => {
    stub([MISSED_SLOT]);
    const user = userEvent.setup();
    render(<InterviewSummaryPanel applicationId="app-1" candidateName="Thandi" jobTitle="HR Business Partner" />);

    await user.click(await screen.findByText(/Didn.t attend/));

    expect(screen.getByRole('dialog')).toBeInTheDocument();
    expect(mockApiFetch.mock.calls.some(([path]) => String(path).includes('/no-show'))).toBe(false);
  });

  it('asks for no reason — the first confirmation in the suite that does not', async () => {
    stub([MISSED_SLOT]);
    const user = userEvent.setup();
    render(<InterviewSummaryPanel applicationId="app-1" candidateName="Thandi" jobTitle="HR Business Partner" />);

    await user.click(await screen.findByText(/Didn.t attend/));

    // Recording an observation of fact has nothing to explain. Ending the candidacy is separate,
    // and that one is a rejection, which has required a reason since #126.
    const dialog = screen.getByRole('dialog');
    expect(within(dialog).queryByRole('textbox')).not.toBeInTheDocument();
    expect(screen.getByText('They did not attend')).toBeEnabled();
  });

  it('posts the actor and nothing else once confirmed', async () => {
    stub([MISSED_SLOT]);
    const user = userEvent.setup();
    render(<InterviewSummaryPanel applicationId="app-1" candidateName="Thandi" jobTitle="HR Business Partner" />);

    await user.click(await screen.findByText(/Didn.t attend/));
    await user.click(screen.getByText('They did not attend'));

    await waitFor(() => expect(mockApiFetch).toHaveBeenCalledWith(
      '/api/interviews/5/no-show?markedBy=user-42',
      expect.objectContaining({ method: 'POST' }),
    ));
  });

  it('keeping the interview records nothing', async () => {
    stub([MISSED_SLOT]);
    const user = userEvent.setup();
    render(<InterviewSummaryPanel applicationId="app-1" candidateName="Thandi" jobTitle="HR Business Partner" />);

    await user.click(await screen.findByText(/Didn.t attend/));
    await user.click(screen.getByText('Keep'));

    expect(screen.queryByRole('dialog')).not.toBeInTheDocument();
    expect(mockApiFetch.mock.calls.some(([path]) => String(path).includes('/no-show'))).toBe(false);
  });
});

/**
 * Register #131 — ending the candidacy is the second decision, and the contrast with the first is
 * the whole design.
 *
 * <p>Recording that somebody did not attend asks for no reason, because it is an observation.
 * Ending their candidacy because of it asks for one, because it is a rejection — and every rejection
 * has carried a reason since register #126. Keeping them apart is what stops a missed interview
 * becoming an automatic rejection, which is a policy call the product should not make for IDC.
 */
describe('InterviewSummaryPanel — ending a candidacy after a no-show', () => {
  it('is not offered until the interview has actually been recorded as a no-show', async () => {
    stub([MISSED_SLOT]);
    render(<InterviewSummaryPanel applicationId="app-1" candidateName="Thandi" jobTitle="HR Business Partner" />);

    await screen.findByText(/Didn.t attend/);
    expect(screen.queryByText('End candidacy')).not.toBeInTheDocument();
  });

  it('is offered once it has been', async () => {
    stub([MARKED_NO_SHOW]);
    render(<InterviewSummaryPanel applicationId="app-1" candidateName="Thandi" jobTitle="HR Business Partner" />);

    expect(await screen.findByText('End candidacy')).toBeInTheDocument();
  });

  it('requires a reason, unlike recording the absence itself', async () => {
    stub([MARKED_NO_SHOW]);
    const user = userEvent.setup();
    render(<InterviewSummaryPanel applicationId="app-1" candidateName="Thandi" jobTitle="HR Business Partner" />);

    await user.click(await screen.findByText('End candidacy'));

    const dialog = screen.getByRole('dialog');
    expect(within(dialog).getByRole('textbox')).toBeInTheDocument();
    expect(within(dialog).getByRole('button', { name: 'End candidacy' })).toBeDisabled();
  });

  it('rejects at the No Show stage, so the board shows why', async () => {
    stub([MARKED_NO_SHOW]);
    const user = userEvent.setup();
    render(<InterviewSummaryPanel applicationId="app-1" candidateName="Thandi" jobTitle="HR Business Partner" />);

    await user.click(await screen.findByText('End candidacy'));
    await user.type(screen.getByRole('textbox'), 'Did not attend and did not respond');
    await user.click(within(screen.getByRole('dialog')).getByRole('button', { name: 'End candidacy' }));

    await waitFor(() => {
      const call = mockApiFetch.mock.calls.find(
        ([path]) => typeof path === 'string' && path.includes('/pipeline/applications/'),
      );
      expect(call).toBeDefined();
      // NO_SHOW rather than the canonical REJECTED: the stage is what distinguishes a candidate who
      // never came from one who was turned down.
      expect(String(call![0])).toContain('rejectionStage=NO_SHOW');
      expect(String(call![0])).toContain('reason=Did+not+attend+and+did+not+respond');
      // The actor is no longer asserted by the client — the principal decides.
      expect(String(call![0])).not.toContain('rejectedBy');
    });
  });
});
