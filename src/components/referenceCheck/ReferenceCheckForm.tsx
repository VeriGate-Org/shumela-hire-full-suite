'use client';

import { useState } from 'react';

interface ReferenceCheckFormProps {
  questions: string[];
  /** Pre-filled when re-rendering after a failed submit, so answers already typed aren't lost. */
  initialAnswers?: string[];
  onSubmit: (answers: string[]) => Promise<void>;
  submitLabel?: string;
  disabled?: boolean;
}

/**
 * The reference-check question form — built once, reused by both the referee-facing public page
 * (`/reference-check/[token]`) and the staff phone-completion panel. Same component, different
 * wrapper/submit handler, so the two paths can never present a differently-shaped form. Register
 * #82.
 */
export default function ReferenceCheckForm({
  questions,
  initialAnswers,
  onSubmit,
  submitLabel = 'Submit',
  disabled = false,
}: ReferenceCheckFormProps) {
  const [answers, setAnswers] = useState<string[]>(
    initialAnswers && initialAnswers.length === questions.length
      ? initialAnswers
      : questions.map(() => ''),
  );
  const [submitting, setSubmitting] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const allAnswered = answers.every((a) => a.trim().length > 0);

  const handleChange = (index: number, value: string) => {
    setAnswers((prev) => {
      const next = [...prev];
      next[index] = value;
      return next;
    });
  };

  const handleSubmit = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!allAnswered || submitting || disabled) return;
    setSubmitting(true);
    setError(null);
    try {
      await onSubmit(answers);
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Something went wrong. Please try again.');
    } finally {
      setSubmitting(false);
    }
  };

  return (
    <form onSubmit={handleSubmit} className="space-y-6">
      {questions.map((question, i) => (
        <div key={i}>
          <label htmlFor={`rc-question-${i}`} className="block text-sm font-medium text-gray-800 mb-1">
            {i + 1}. {question}
          </label>
          <textarea
            id={`rc-question-${i}`}
            value={answers[i]}
            onChange={(e) => handleChange(i, e.target.value)}
            disabled={disabled || submitting}
            rows={3}
            required
            className="w-full rounded-md border border-gray-300 px-3 py-2 text-sm focus:outline-none focus:ring-2 focus:ring-[#05527E] disabled:bg-gray-100"
          />
        </div>
      ))}

      {error && (
        <p className="text-sm text-red-600" role="alert">
          {error}
        </p>
      )}

      <button
        type="submit"
        disabled={!allAnswered || submitting || disabled}
        className="inline-flex items-center rounded-md bg-[#05527E] px-5 py-2.5 text-sm font-semibold text-white hover:bg-[#043f61] disabled:opacity-50 disabled:cursor-not-allowed"
      >
        {submitting ? 'Submitting…' : submitLabel}
      </button>
    </form>
  );
}
