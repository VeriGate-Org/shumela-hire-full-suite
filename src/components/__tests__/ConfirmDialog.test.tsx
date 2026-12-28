import React from 'react';
import { render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import ConfirmDialog from '../ConfirmDialog';

/**
 * Register #126 — the reason half of "confirm, and say why".
 *
 * <p>The dialog could only confirm. Five of the eight destructive call sites filled the gap
 * themselves and filled it badly, so the behaviour these tests pin is the behaviour those call
 * sites now depend on: a required reason cannot be skipped, and what the caller receives is what
 * the user actually typed.
 *
 * <p>The event-as-reason case below is the one worth keeping: `onClick={onConfirm}` typechecked
 * perfectly well while `onConfirm` took no parameters, and would have started handing React's
 * click event to the reason parameter the moment the signature widened — recording a
 * SyntheticEvent as somebody's stated reason for rejecting a candidate.
 */
describe('ConfirmDialog', () => {
  const base = {
    open: true,
    title: 'Reject application',
    message: 'This is final.',
    onCancel: jest.fn(),
  };

  beforeEach(() => jest.clearAllMocks());

  it('renders no reason field unless a label is given', () => {
    render(<ConfirmDialog {...base} onConfirm={jest.fn()} />);

    expect(screen.queryByRole('textbox')).not.toBeInTheDocument();
  });

  it('passes undefined, not an event, when there is no reason field', async () => {
    const onConfirm = jest.fn();
    render(<ConfirmDialog {...base} onConfirm={onConfirm} />);

    await userEvent.click(screen.getByRole('button', { name: 'Confirm' }));

    expect(onConfirm).toHaveBeenCalledWith(undefined);
  });

  it('holds confirm disabled while a required reason is blank', async () => {
    render(
      <ConfirmDialog {...base} reasonLabel="Rejection reason" reasonRequired onConfirm={jest.fn()} />,
    );

    const confirm = screen.getByRole('button', { name: 'Confirm' });
    expect(confirm).toBeDisabled();

    // Whitespace is not a reason.
    await userEvent.type(screen.getByRole('textbox'), '   ');
    expect(confirm).toBeDisabled();

    await userEvent.type(screen.getByRole('textbox'), 'Role withdrawn');
    expect(confirm).toBeEnabled();
  });

  it('hands the trimmed reason to onConfirm', async () => {
    const onConfirm = jest.fn();
    render(
      <ConfirmDialog {...base} reasonLabel="Rejection reason" reasonRequired onConfirm={onConfirm} />,
    );

    await userEvent.type(screen.getByRole('textbox'), '  Position filled internally  ');
    await userEvent.click(screen.getByRole('button', { name: 'Confirm' }));

    expect(onConfirm).toHaveBeenCalledWith('Position filled internally');
  });

  it('allows a blank confirm when the reason is optional', async () => {
    const onConfirm = jest.fn();
    render(<ConfirmDialog {...base} reasonLabel="Notes" onConfirm={onConfirm} />);

    const confirm = screen.getByRole('button', { name: 'Confirm' });
    expect(confirm).toBeEnabled();
    await userEvent.click(confirm);

    // Empty rather than a stand-in sentence: a null reason is a true statement, 'Rejected' is not.
    expect(onConfirm).toHaveBeenCalledWith('');
  });

  it('clears the reason between openings', async () => {
    const onConfirm = jest.fn();
    const { rerender } = render(
      <ConfirmDialog {...base} reasonLabel="Rejection reason" reasonRequired onConfirm={onConfirm} />,
    );

    await userEvent.type(screen.getByRole('textbox'), 'First candidate');

    // One dialog instance serves every row on a list page. Without the reset, row two is
    // confirmed with the reason typed for row one.
    rerender(
      <ConfirmDialog
        {...base}
        open={false}
        reasonLabel="Rejection reason"
        reasonRequired
        onConfirm={onConfirm}
      />,
    );
    rerender(
      <ConfirmDialog {...base} reasonLabel="Rejection reason" reasonRequired onConfirm={onConfirm} />,
    );

    expect(screen.getByRole('textbox')).toHaveValue('');
    expect(screen.getByRole('button', { name: 'Confirm' })).toBeDisabled();
  });

  it('cards itself with theme-aware tokens, not bg-white/dark:bg-gray-800', () => {
    // The card rendered light-on-light in dark mode: this codebase's gray scale is inverted for
    // dark mode (gray-800 is a near-white, not a near-black), so `dark:bg-gray-800` — the
    // conventional Tailwind pattern everywhere else — put the card background light while the
    // title/message text (correctly theme-aware via `text-foreground`) went light too. `bg-card`
    // is the same token `Modal.tsx`/`SlideOverDrawer.tsx` already use for exactly this.
    render(<ConfirmDialog {...base} onConfirm={jest.fn()} />);

    const card = screen.getByRole('dialog');
    expect(card.className).toContain('bg-card');
    expect(card.className).not.toMatch(/\bbg-white\b/);
    expect(card.className).not.toMatch(/dark:bg-gray-\d+/);
  });
});
