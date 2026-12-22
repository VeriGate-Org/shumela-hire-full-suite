'use client';

import { useState, useEffect } from 'react';
import { useRouter } from 'next/navigation';
import PageWrapper from '@/components/PageWrapper';
import IdentityBand from '@/components/record/IdentityBand';
import { useSecurity } from '@/contexts/SecurityContext';
import { referenceCheckService } from '@/services/referenceCheckService';
import {
  PlusIcon,
  TrashIcon,
  ChevronUpIcon,
  ChevronDownIcon,
  CheckIcon,
} from '@heroicons/react/24/outline';

/**
 * The questions every referee is asked, for every reference check in this tenant. Gated to
 * ADMIN/HR_MANAGER both here and on the backend — unlike custom fields, this isn't a day-to-day
 * recruiting action, it's a change to what every future reference check asks.
 */
export default function ReferenceCheckQuestionsPage() {
  const { hasRole, isLoading: authLoading } = useSecurity();
  const router = useRouter();
  const isAuthorised = hasRole('ADMIN') || hasRole('HR_MANAGER');

  const [questions, setQuestions] = useState<string[]>([]);
  const [loading, setLoading] = useState(true);
  const [saving, setSaving] = useState(false);
  const [saved, setSaved] = useState(false);

  useEffect(() => {
    if (!authLoading && !isAuthorised) {
      router.replace('/dashboard');
    }
  }, [authLoading, isAuthorised, router]);

  useEffect(() => {
    if (authLoading || !isAuthorised) return;
    referenceCheckService
      .getCurrentQuestions()
      .then(setQuestions)
      .catch(() => setQuestions([]))
      .finally(() => setLoading(false));
  }, [authLoading, isAuthorised]);

  const updateQuestion = (index: number, value: string) => {
    setSaved(false);
    setQuestions((qs) => qs.map((q, i) => (i === index ? value : q)));
  };

  const removeQuestion = (index: number) => {
    setSaved(false);
    setQuestions((qs) => qs.filter((_, i) => i !== index));
  };

  const addQuestion = () => {
    setSaved(false);
    setQuestions((qs) => [...qs, '']);
  };

  const moveQuestion = (index: number, direction: -1 | 1) => {
    setSaved(false);
    setQuestions((qs) => {
      const target = index + direction;
      if (target < 0 || target >= qs.length) return qs;
      const next = [...qs];
      [next[index], next[target]] = [next[target], next[index]];
      return next;
    });
  };

  const handleSave = async () => {
    setSaving(true);
    setSaved(false);
    try {
      const result = await referenceCheckService.updateQuestions(questions);
      setQuestions(result);
      setSaved(true);
    } catch (err) {
      alert(err instanceof Error ? err.message : 'Failed to save the question set');
    } finally {
      setSaving(false);
    }
  };

  if (authLoading || !isAuthorised) {
    return null;
  }

  return (
    <PageWrapper>
      <IdentityBand
        eyebrow="Settings"
        title="Reference Check Questions"
        subtitle="Asked of every referee, for every reference check in this tenant — editing this does not change what an already-completed check appears to have asked."
        actions={
          <button
            type="button"
            onClick={addQuestion}
            className="btn-secondary inline-flex items-center gap-2"
          >
            <PlusIcon className="w-4 h-4" /> Add question
          </button>
        }
      />
      <div className="enterprise-card p-6 space-y-4">
        {loading ? (
          <div className="space-y-3">
            {[0, 1, 2, 3].map((i) => (
              <div key={i} className="h-11 rounded-control loading-shimmer" />
            ))}
          </div>
        ) : questions.length === 0 ? (
          <p className="text-sm text-muted-foreground">
            No questions configured. Add at least one before saving.
          </p>
        ) : (
          <ul className="space-y-2">
            {questions.map((question, index) => (
              <li key={index} className="flex items-start gap-2">
                <div className="flex flex-col pt-1.5">
                  <button
                    type="button"
                    onClick={() => moveQuestion(index, -1)}
                    disabled={index === 0}
                    className="w-6 h-6 flex items-center justify-center text-muted-foreground hover:text-primary disabled:opacity-30 disabled:cursor-default"
                    title="Move up"
                  >
                    <ChevronUpIcon className="w-4 h-4" />
                  </button>
                  <button
                    type="button"
                    onClick={() => moveQuestion(index, 1)}
                    disabled={index === questions.length - 1}
                    className="w-6 h-6 flex items-center justify-center text-muted-foreground hover:text-primary disabled:opacity-30 disabled:cursor-default"
                    title="Move down"
                  >
                    <ChevronDownIcon className="w-4 h-4" />
                  </button>
                </div>
                <textarea
                  value={question}
                  onChange={(e) => updateQuestion(index, e.target.value)}
                  rows={2}
                  className="form-input w-full resize-none"
                  placeholder="Question text"
                />
                <button
                  type="button"
                  onClick={() => removeQuestion(index)}
                  className="w-8 h-8 flex-shrink-0 flex items-center justify-center rounded-md text-muted-foreground hover:bg-surface-pink hover:text-accent-pink transition-colors"
                  title="Remove question"
                >
                  <TrashIcon className="w-4 h-4" />
                </button>
              </li>
            ))}
          </ul>
        )}

        <div className="flex items-center gap-3 pt-2">
          <button
            type="button"
            onClick={handleSave}
            disabled={saving || loading || questions.length === 0}
            className="btn-cta inline-flex items-center gap-2 disabled:opacity-50"
          >
            <CheckIcon className="w-3.5 h-3.5" />
            {saving ? 'Saving…' : 'Save questions'}
          </button>
          {saved && <span className="text-sm text-accent-teal font-medium">Saved</span>}
        </div>
      </div>
    </PageWrapper>
  );
}
