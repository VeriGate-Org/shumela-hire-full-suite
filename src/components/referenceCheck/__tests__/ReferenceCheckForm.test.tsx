import React from 'react';
import { render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import ReferenceCheckForm from '../ReferenceCheckForm';

const QUESTIONS = ['How long have you known them?', 'Would you re-employ them?'];

/**
 * This one component renders both the referee-facing public page and the staff
 * phone-completion screen (register #82) — pinned here so the two modes can never silently
 * diverge, since both just pass a different `onSubmit` handler to the same form.
 */
describe('ReferenceCheckForm', () => {
  it('renders every question from the template, in order', () => {
    render(<ReferenceCheckForm questions={QUESTIONS} onSubmit={jest.fn()} />);

    expect(screen.getByText('1. How long have you known them?')).toBeInTheDocument();
    expect(screen.getByText('2. Would you re-employ them?')).toBeInTheDocument();
  });

  it('disables submit until every question has an answer', async () => {
    const user = userEvent.setup();
    render(<ReferenceCheckForm questions={QUESTIONS} onSubmit={jest.fn()} />);

    const submit = screen.getByRole('button', { name: /submit/i });
    expect(submit).toBeDisabled();

    await user.type(screen.getByLabelText('1. How long have you known them?'), 'Three years');
    expect(submit).toBeDisabled();

    await user.type(screen.getByLabelText('2. Would you re-employ them?'), 'Yes, absolutely');
    expect(submit).toBeEnabled();
  });

  it('calls onSubmit with answers in the same order as the questions', async () => {
    const user = userEvent.setup();
    const onSubmit = jest.fn().mockResolvedValue(undefined);
    render(<ReferenceCheckForm questions={QUESTIONS} onSubmit={onSubmit} />);

    await user.type(screen.getByLabelText('1. How long have you known them?'), 'Three years');
    await user.type(screen.getByLabelText('2. Would you re-employ them?'), 'Yes');
    await user.click(screen.getByRole('button', { name: /submit/i }));

    await waitFor(() => expect(onSubmit).toHaveBeenCalledWith(['Three years', 'Yes']));
  });

  it('shows the thrown error message instead of silently failing', async () => {
    const user = userEvent.setup();
    const onSubmit = jest.fn().mockRejectedValue(new Error('This reference check link is no longer valid.'));
    render(<ReferenceCheckForm questions={QUESTIONS} onSubmit={onSubmit} />);

    await user.type(screen.getByLabelText('1. How long have you known them?'), 'A');
    await user.type(screen.getByLabelText('2. Would you re-employ them?'), 'B');
    await user.click(screen.getByRole('button', { name: /submit/i }));

    expect(await screen.findByRole('alert')).toHaveTextContent('This reference check link is no longer valid.');
  });

  it('disabled prop blocks both the inputs and the submit button — the already-completed read-only case', () => {
    render(<ReferenceCheckForm questions={QUESTIONS} onSubmit={jest.fn()} disabled />);

    expect(screen.getByLabelText('1. How long have you known them?')).toBeDisabled();
    expect(screen.getByRole('button', { name: /submit/i })).toBeDisabled();
  });

  it('pre-fills from initialAnswers so a failed submit does not lose what was already typed', () => {
    render(
      <ReferenceCheckForm
        questions={QUESTIONS}
        initialAnswers={['Three years', 'Yes']}
        onSubmit={jest.fn()}
      />,
    );

    expect(screen.getByLabelText('1. How long have you known them?')).toHaveValue('Three years');
    expect(screen.getByRole('button', { name: /submit/i })).toBeEnabled();
  });

  it('ignores a mismatched initialAnswers length rather than crashing', () => {
    render(
      <ReferenceCheckForm
        questions={QUESTIONS}
        initialAnswers={['Only one']}
        onSubmit={jest.fn()}
      />,
    );

    expect(screen.getByLabelText('1. How long have you known them?')).toHaveValue('');
  });
});
