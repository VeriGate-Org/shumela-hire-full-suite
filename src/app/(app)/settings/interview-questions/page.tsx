'use client';

import { useState, useEffect, useCallback } from 'react';
import { useRouter } from 'next/navigation';
import PageWrapper from '@/components/PageWrapper';
import IdentityBand from '@/components/record/IdentityBand';
import { useSecurity } from '@/contexts/SecurityContext';
import { useAuth } from '@/contexts/AuthContext';
import { useToast } from '@/components/Toast';
import {
  interviewQuestionBankService,
  InterviewQuestionSet,
  InterviewQuestionCategory,
} from '@/services/interviewQuestionBankService';
import { PlusIcon, TrashIcon } from '@heroicons/react/24/outline';
import AiAssistPanel from '@/components/ai/AiAssistPanel';
import AiInterviewQuestionGenerator from '@/components/ai/AiInterviewQuestionGenerator';
import { GeneratedQuestion } from '@/types/ai';

const CATEGORIES: InterviewQuestionCategory[] = ['TECHNICAL', 'BEHAVIOURAL', 'MOTIVATIONAL'];

/**
 * The structured interview question bank — register #90. Reusable question sets panels score
 * against instead of free-text Interview.questions/.answers. Gated to ADMIN/HR_MANAGER/
 * RECRUITER/HR_ADMINISTRATOR, matching the backend's write endpoints on
 * InterviewQuestionBankController — this page's own check previously left RECRUITER out, so a
 * Recruiter who could already create/edit sets via the API was redirected away from the one
 * screen meant for managing them directly.
 *
 * <p>Register #106's follow-up: "AI Interview Questions" used to sit at the bottom of the
 * Interviews list page, generating into a set picked from its own disconnected dropdown — a
 * second, parallel path to the same data this page already manages directly, with no relation to
 * anything on that operational dashboard. Moved here, generating straight into whichever set is
 * selected on the left.
 */
export default function InterviewQuestionsPage() {
  const { hasRole, isLoading: authLoading } = useSecurity();
  const { user } = useAuth();
  const { toast } = useToast();
  const router = useRouter();
  const isAuthorised = hasRole('ADMIN') || hasRole('HR_MANAGER') || hasRole('RECRUITER') || hasRole('HR_ADMINISTRATOR');

  const [sets, setSets] = useState<InterviewQuestionSet[]>([]);
  const [selectedSetId, setSelectedSetId] = useState('');
  const [loading, setLoading] = useState(true);
  const [newSetTitle, setNewSetTitle] = useState('');
  const [creating, setCreating] = useState(false);

  const [questionText, setQuestionText] = useState('');
  const [questionCategory, setQuestionCategory] = useState<InterviewQuestionCategory>('TECHNICAL');
  const [questionCompetency, setQuestionCompetency] = useState('');
  const [questionEssential, setQuestionEssential] = useState(false);
  const [addingQuestion, setAddingQuestion] = useState(false);

  useEffect(() => {
    if (!authLoading && !isAuthorised) {
      router.replace('/dashboard');
    }
  }, [authLoading, isAuthorised, router]);

  const loadSets = useCallback(async () => {
    const result = await interviewQuestionBankService.getGenericSets();
    setSets(result);
    setSelectedSetId((prev) => (prev && result.some((s) => s.id === prev) ? prev : result[0]?.id || ''));
  }, []);

  useEffect(() => {
    if (authLoading || !isAuthorised) return;
    setLoading(true);
    loadSets().finally(() => setLoading(false));
  }, [authLoading, isAuthorised, loadSets]);

  const selectedSet = sets.find((s) => s.id === selectedSetId) || null;

  const handleCreateSet = async () => {
    if (!newSetTitle.trim() || !user?.id) return;
    setCreating(true);
    try {
      const created = await interviewQuestionBankService.createSet(newSetTitle.trim(), user.id);
      if (created) {
        setSets((prev) => [...prev, created]);
        setSelectedSetId(created.id);
        setNewSetTitle('');
      }
    } finally {
      setCreating(false);
    }
  };

  const handleAddQuestion = async () => {
    if (!selectedSet || !questionText.trim()) return;
    setAddingQuestion(true);
    try {
      const updated = await interviewQuestionBankService.addQuestion(selectedSet.id, {
        text: questionText.trim(),
        category: questionCategory,
        competencyName: questionCompetency.trim() || null,
        essential: questionEssential,
      });
      if (updated) {
        setSets((prev) => prev.map((s) => (s.id === updated.id ? updated : s)));
        setQuestionText('');
        setQuestionCompetency('');
        setQuestionEssential(false);
      }
    } finally {
      setAddingQuestion(false);
    }
  };

  const handleRemoveQuestion = async (questionId: string) => {
    if (!selectedSet) return;
    const updated = await interviewQuestionBankService.removeQuestion(selectedSet.id, questionId);
    if (updated) {
      setSets((prev) => prev.map((s) => (s.id === updated.id ? updated : s)));
    }
  };

  /**
   * Register #106: generates straight into whichever set is already selected on the left — the
   * AI panel's own "Add to question set" dropdown it carried on /interviews is gone, since this
   * page already has one.
   */
  const handleApplyAiQuestions = async (questions: GeneratedQuestion[]) => {
    if (!selectedSet) return;
    const ok = await interviewQuestionBankService.importFromAi(selectedSet.id, questions);
    if (ok) {
      toast(`Added ${questions.length} question(s) to "${selectedSet.title}"`, 'success');
      loadSets();
    } else {
      toast('Could not add the generated questions to this set', 'error');
    }
  };

  if (authLoading || !isAuthorised) {
    return null;
  }

  return (
    <PageWrapper>
      <IdentityBand
        eyebrow="Settings"
        title="Interview Question Bank"
        subtitle="Reusable technical and behavioural question sets interview panels score against — editing a set does not change scores already recorded against its questions."
      />
      <div className="grid grid-cols-1 lg:grid-cols-3 gap-6">
        <div className="enterprise-card p-6 space-y-4 lg:col-span-1">
          <h3 className="text-sm font-semibold text-foreground">Question sets</h3>
          {loading ? (
            <div className="space-y-2">
              {[0, 1].map((i) => <div key={i} className="h-9 rounded-control loading-shimmer" />)}
            </div>
          ) : sets.length === 0 ? (
            <p className="text-sm text-muted-foreground">No question sets yet.</p>
          ) : (
            <ul className="space-y-1">
              {sets.map((set) => (
                <li key={set.id}>
                  <button
                    type="button"
                    onClick={() => setSelectedSetId(set.id)}
                    className={`w-full text-left px-3 py-2 rounded-control text-sm ${
                      set.id === selectedSetId ? 'bg-primary/10 text-primary font-medium' : 'hover:bg-muted'
                    }`}
                  >
                    {set.title} <span className="text-muted-foreground">({set.questions.length})</span>
                  </button>
                </li>
              ))}
            </ul>
          )}
          <div className="flex gap-2 pt-2 border-t border-border">
            <input
              type="text"
              value={newSetTitle}
              onChange={(e) => setNewSetTitle(e.target.value)}
              placeholder="New set name"
              className="form-input w-full text-sm"
            />
            <button
              type="button"
              onClick={handleCreateSet}
              disabled={creating || !newSetTitle.trim()}
              className="btn-secondary inline-flex items-center gap-1 whitespace-nowrap disabled:opacity-50"
            >
              <PlusIcon className="w-4 h-4" /> New
            </button>
          </div>
        </div>

        <div className="enterprise-card p-6 space-y-4 lg:col-span-2">
          {!selectedSet ? (
            <p className="text-sm text-muted-foreground">Select or create a question set to manage its questions.</p>
          ) : (
            <>
              <h3 className="text-sm font-semibold text-foreground">{selectedSet.title}</h3>
              {selectedSet.questions.length === 0 ? (
                <p className="text-sm text-muted-foreground">No questions yet.</p>
              ) : (
                <ul className="space-y-2">
                  {selectedSet.questions.map((question) => (
                    <li key={question.id} className="flex items-start justify-between gap-2 p-3 rounded-control bg-muted/50">
                      <div>
                        <p className="text-sm text-foreground">{question.text}</p>
                        <p className="text-xs text-muted-foreground mt-1">
                          {question.category}
                          {question.competencyName && ` · ${question.competencyName}`}
                          {question.essential && ' · Essential'}
                        </p>
                      </div>
                      <button
                        type="button"
                        onClick={() => handleRemoveQuestion(question.id)}
                        className="w-8 h-8 flex-shrink-0 flex items-center justify-center rounded-md text-muted-foreground hover:bg-surface-pink hover:text-accent-pink transition-colors"
                        title="Remove question"
                      >
                        <TrashIcon className="w-4 h-4" />
                      </button>
                    </li>
                  ))}
                </ul>
              )}

              <div className="pt-4 border-t border-border space-y-3">
                <h4 className="text-xs font-semibold uppercase tracking-wider text-muted-foreground">Add a question</h4>
                <textarea
                  value={questionText}
                  onChange={(e) => setQuestionText(e.target.value)}
                  rows={2}
                  className="form-input w-full resize-none"
                  placeholder="Question text"
                />
                <div className="flex flex-wrap items-center gap-3">
                  <select
                    value={questionCategory}
                    onChange={(e) => setQuestionCategory(e.target.value as InterviewQuestionCategory)}
                    className="form-input text-sm"
                  >
                    {CATEGORIES.map((category) => (
                      <option key={category} value={category}>{category}</option>
                    ))}
                  </select>
                  <input
                    type="text"
                    value={questionCompetency}
                    onChange={(e) => setQuestionCompetency(e.target.value)}
                    placeholder="Competency (optional, behavioural only)"
                    className="form-input text-sm flex-1 min-w-[220px]"
                  />
                  <label className="flex items-center gap-1.5 text-sm text-foreground">
                    <input
                      type="checkbox"
                      checked={questionEssential}
                      onChange={(e) => setQuestionEssential(e.target.checked)}
                    />
                    Essential
                  </label>
                  <button
                    type="button"
                    onClick={handleAddQuestion}
                    disabled={addingQuestion || !questionText.trim()}
                    className="btn-cta inline-flex items-center gap-2 disabled:opacity-50"
                  >
                    <PlusIcon className="w-4 h-4" /> {addingQuestion ? 'Adding…' : 'Add question'}
                  </button>
                </div>
              </div>

              <div className="pt-4 border-t border-border">
                <AiAssistPanel
                  title="Generate questions with AI"
                  feature="AI_INTERVIEW_QUESTIONS"
                  description="Generate role-specific interview questions, added straight into this set"
                >
                  <AiInterviewQuestionGenerator onApply={handleApplyAiQuestions} />
                </AiAssistPanel>
              </div>
            </>
          )}
        </div>
      </div>
    </PageWrapper>
  );
}
