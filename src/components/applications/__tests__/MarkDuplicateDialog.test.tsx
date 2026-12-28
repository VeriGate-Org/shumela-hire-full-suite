import React from 'react';
import { render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import MarkDuplicateDialog from '../MarkDuplicateDialog';

jest.mock('@/lib/api-fetch', () => ({
  apiFetch: jest.fn(),
  refusalMessage: jest.fn(async () => 'refused'),
}));

const { apiFetch } = jest.requireMock('@/lib/api-fetch') as { apiFetch: jest.Mock };

const OTHERS = [
  { id: 'app-orig', jobTitle: 'HR Business Partner', statusDisplayName: 'Interview Scheduled', submittedAt: '2026-11-02T09:00:00' },
  { id: 'app-dup', jobTitle: 'HR Business Partner', statusDisplayName: 'Screening', submittedAt: '2026-11-09T09:00:00' },
  { id: 'app-third', jobTitle: 'Analyst', statusDisplayName: 'Submitted', submittedAt: '2026-10-01T09:00:00' },
];

type Other = { id: string; jobTitle?: string; statusDisplayName?: string; submittedAt?: string };

function stub(list: Other[] = OTHERS) {
  apiFetch.mockReset();
  apiFetch.mockImplementation((path: string) => {
    if (String(path).includes('/api/applications/applicant/')) {
      return Promise.resolve({ ok: true, json: async () => list });
    }
    return Promise.resolve({ ok: true, json: async () => ({}), text: async () => '' });
  });
}

const open = () =>
  render(
    <MarkDuplicateDialog
      open
      applicationId="app-dup"
      applicantId="applicant-1"
      candidateName="Thandi Mahlangu"
      onCancel={jest.fn()}
      onDone={jest.fn()}
    />,
  );

/**
 * Register #133 — recording that one application duplicates another.
 *
 * <p>What stood here before was an AI panel that offered to "check for existing candidates with
 * matching name, email, or ID number" and could not read the talent pool at all, answering "No
 * duplicate candidates detected." every time. It was live for IDC in production. This replaces a
 * guess with a record of something a person actually found.
 */
describe('MarkDuplicateDialog', () => {
  beforeEach(() => stub());

  it('never offers this application as its own original', async () => {
    open();

    await screen.findByRole('combobox');
    // The server refuses a self-reference; showing it would invite the mistake.
    expect(screen.queryByRole('option', { name: /Screening/ })).not.toBeInTheDocument();
    expect(screen.getByRole('option', { name: /Interview Scheduled/ })).toBeInTheDocument();
    expect(screen.getByRole('option', { name: /Analyst/ })).toBeInTheDocument();
  });

  it('requires both the original and a reason', async () => {
    open();
    await screen.findByRole('combobox');

    const confirm = screen.getByRole('button', { name: /mark as duplicate/i });
    expect(confirm).toBeDisabled();

    await userEvent.selectOptions(screen.getByRole('combobox'), 'app-orig');
    expect(confirm).toBeDisabled();

    // The link says which; the reason says why this copy and not the other.
    await userEvent.type(screen.getByLabelText(/^reason/i), 'Applied twice to the same post');
    expect(confirm).toBeEnabled();
  });

  it('a whitespace reason is not a reason', async () => {
    open();
    await screen.findByRole('combobox');

    await userEvent.selectOptions(screen.getByRole('combobox'), 'app-orig');
    await userEvent.type(screen.getByLabelText(/^reason/i), '   ');

    expect(screen.getByRole('button', { name: /mark as duplicate/i })).toBeDisabled();
  });

  it('posts the stage, the reason and the chosen original', async () => {
    open();
    await screen.findByRole('combobox');

    await userEvent.selectOptions(screen.getByRole('combobox'), 'app-orig');
    await userEvent.type(screen.getByLabelText(/^reason/i), 'Keeping the earlier submission');
    await userEvent.click(screen.getByRole('button', { name: /mark as duplicate/i }));

    await waitFor(() => {
      const call = apiFetch.mock.calls.find(([p]) => String(p).includes('/reject?'));
      expect(call).toBeDefined();
      const url = String(call![0]);
      expect(url).toContain('/api/pipeline/applications/app-dup/reject');
      expect(url).toContain('rejectionStage=DUPLICATE');
      expect(url).toContain('duplicateOfApplicationId=app-orig');
      expect(url).toContain('reason=Keeping+the+earlier+submission');
    });
  });

  it('says so plainly when there is nothing to duplicate', async () => {
    stub([{ id: 'app-dup', jobTitle: 'HR Business Partner' }]);
    open();

    expect(await screen.findByText(/no other applications/i)).toBeInTheDocument();
    expect(screen.queryByRole('combobox')).not.toBeInTheDocument();
    expect(screen.getByRole('button', { name: /mark as duplicate/i })).toBeDisabled();
  });

  it('tells the user the candidate is not emailed', async () => {
    open();

    // The point users most need to know, and the thing that made this safe to build: their other
    // application carries on, so no rejection goes out.
    expect(await screen.findByText(/candidate is not emailed/i)).toBeInTheDocument();
  });

  it('surfaces a server refusal rather than closing silently', async () => {
    open();
    await screen.findByRole('combobox');
    await userEvent.selectOptions(screen.getByRole('combobox'), 'app-orig');
    await userEvent.type(screen.getByLabelText(/^reason/i), 'Duplicate submission');

    apiFetch.mockImplementation((path: string) => {
      if (String(path).includes('/reject?')) return Promise.resolve({ ok: false, status: 400 });
      return Promise.resolve({ ok: true, json: async () => OTHERS });
    });
    await userEvent.click(screen.getByRole('button', { name: /mark as duplicate/i }));

    expect(await screen.findByText('refused')).toBeInTheDocument();
  });
});
