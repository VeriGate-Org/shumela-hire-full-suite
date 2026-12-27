import React from 'react';
import { render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import ShortlistButton from '../ShortlistButton';

jest.mock('@/contexts/AuthContext', () => ({
  useAuth: () => ({ user: { role: 'HR_MANAGER' } }),
}));

const toast = jest.fn();
jest.mock('@/components/Toast', () => ({
  useToast: () => ({ toast: (...args: unknown[]) => toast(...args) }),
}));

jest.mock('@/lib/api-fetch', () => ({
  apiFetch: jest.fn(),
  refusalMessage: jest.fn(async () => 'refused'),
}));

const { apiFetch } = jest.requireMock('@/lib/api-fetch') as { apiFetch: jest.Mock };

const bodyOf = (call: unknown[]) => JSON.parse((call[1] as { body: string }).body);

/**
 * Register #126 — the two directions of this toggle are not equally consequential.
 *
 * <p>Removing a candidate from a shortlist used to fire on the click, with the reason hardcoded to
 * `'Removed from the shortlist'`. `ShortlistingService` stores that as `overrideReason` — the same
 * field the panel-override screen fills from a required textarea, and the same field the audit
 * trail reads back as somebody's stated reason. The identical decision was therefore recorded
 * honestly or fabricated depending only on which screen it was taken from.
 */
describe('ShortlistButton', () => {
  beforeEach(() => {
    apiFetch.mockReset();
    toast.mockReset();
    apiFetch.mockResolvedValue({ ok: true, json: async () => ({ shortlisted: false }) });
  });

  it('adds to the shortlist on a single click — the reversible direction stays cheap', async () => {
    render(<ShortlistButton applicationId="app-1" shortlisted={false} candidateName="Thandi M" />);

    await userEvent.click(screen.getByRole('button', { name: /shortlist/i }));

    const write = apiFetch.mock.calls.find((c) => (c[1] as { method?: string })?.method === 'POST');
    expect(write).toBeDefined();
    expect(bodyOf(write!)).toEqual({
      include: true,
      // True of where the click happened, rather than a stand-in for a judgement nobody made.
      reason: 'Shortlisted from the candidate record',
    });
    expect(screen.queryByRole('dialog')).not.toBeInTheDocument();
  });

  it('does not remove on the click — it asks first', async () => {
    render(<ShortlistButton applicationId="app-1" shortlisted candidateName="Thandi M" />);

    await userEvent.click(screen.getByRole('button', { name: /shortlisted/i }));

    expect(apiFetch.mock.calls.filter((c) => (c[1] as { method?: string })?.method === 'POST'))
      .toHaveLength(0);
    expect(screen.getByRole('dialog')).toBeInTheDocument();
  });

  it('will not remove until a reason is given', async () => {
    render(<ShortlistButton applicationId="app-1" shortlisted candidateName="Thandi M" />);

    await userEvent.click(screen.getByRole('button', { name: /shortlisted/i }));

    expect(screen.getByRole('button', { name: /remove from shortlist/i })).toBeDisabled();
  });

  it('sends the typed reason rather than the old literal', async () => {
    render(<ShortlistButton applicationId="app-1" shortlisted candidateName="Thandi M" />);

    await userEvent.click(screen.getByRole('button', { name: /shortlisted/i }));
    await userEvent.type(
      screen.getByRole('textbox'),
      'Does not meet the minimum qualification requirement',
    );
    await userEvent.click(screen.getByRole('button', { name: /remove from shortlist/i }));

    const write = apiFetch.mock.calls.find((c) => (c[1] as { method?: string })?.method === 'POST');
    expect(bodyOf(write!)).toEqual({
      include: false,
      reason: 'Does not meet the minimum qualification requirement',
    });
  });

  it('cancelling leaves the candidate shortlisted and writes nothing', async () => {
    render(<ShortlistButton applicationId="app-1" shortlisted candidateName="Thandi M" />);

    await userEvent.click(screen.getByRole('button', { name: /shortlisted/i }));
    await userEvent.click(screen.getByRole('button', { name: 'Cancel' }));

    expect(apiFetch.mock.calls.filter((c) => (c[1] as { method?: string })?.method === 'POST'))
      .toHaveLength(0);
    expect(screen.queryByRole('dialog')).not.toBeInTheDocument();
    expect(screen.getByRole('button', { name: /shortlisted/i })).toBeInTheDocument();
  });

  it('confirms on the icon variant too, not just the labelled buttons', async () => {
    render(<ShortlistButton applicationId="app-1" shortlisted variant="icon" candidateName="Thandi M" />);

    await userEvent.click(screen.getByRole('button', { name: /remove from shortlist/i }));

    // Three render branches each returned a bare <button>; a dialog added to only one of them
    // would have left the other two removing on a click exactly as before.
    expect(screen.getByRole('dialog')).toBeInTheDocument();
  });
});
