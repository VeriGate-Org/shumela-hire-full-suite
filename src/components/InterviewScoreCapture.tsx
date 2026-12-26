'use client';

import React, { useCallback, useEffect, useMemo, useState } from 'react';
import { useAuth } from '@/contexts/AuthContext';
import { apiFetch } from '@/lib/api-fetch';
import { useToast } from '@/components/Toast';
import {
  interviewQuestionBankService,
  InterviewQuestionSet,
  InterviewQuestionCategory,
} from '@/services/interviewQuestionBankService';
import AttachedGuideLink from '@/components/documents/AttachedGuideLink';
import RescheduleRequestPanel from '@/components/RescheduleRequestPanel';
import {
  interviewScoringService,
  InterviewQuestionScore,
  SectionAverage,
} from '@/services/interviewScoringService';

interface Interview {
  id: number;
  title: string;
  questionSetId?: string;
  interviewGuideDocumentId?: string | null;
  application: {
    id: number;
    applicant: { id: number; name: string; surname: string; email: string };
    jobPosting: { id: number; title: string; department: string };
  };
}

interface InterviewScoreCaptureProps {
  interview: Interview;
  onSuccess?: (interviewId: number) => void;
  onCancel?: () => void;
  /** Reassigning the question set after it's already been assigned is deliberately not offered
   *  here — scores already recorded stay snapshotted against the original questions regardless,
   *  but changing the set mid-scoring would be confusing in this view. Assignment happens once,
   *  before the first score is captured. */
}

const RECOMMENDATIONS = [
  { value: 'HIRE', label: 'Recommend for Hire', color: 'text-green-600' },
  { value: 'CONSIDER', label: 'Consider with Reservations', color: 'text-yellow-600' },
  { value: 'REJECT', label: 'Do Not Recommend', color: 'text-red-600' },
  { value: 'ANOTHER_ROUND', label: 'Recommend Another Round', color: 'text-gold-700' },
  { value: 'ON_HOLD', label: 'Put on Hold', color: 'text-muted-foreground' },
  { value: 'SECOND_OPINION', label: 'Needs Second Opinion', color: 'text-gold-700' },
] as const;

const SECTION_LABELS: Record<InterviewQuestionCategory, string> = {
  TECHNICAL: 'Technical Questions',
  BEHAVIOURAL: 'Behavioural Questions',
  MOTIVATIONAL: 'Motivational Fit Questions',
};

/**
 * Register #90, with the legacy fallback retired in #99: the sole interviewer-facing feedback
 * form, replacing the old four generic star-rating sliders — renders the interview's assigned
 * question set, grouped by section, each question scored 1–5 with an optional note, live section
 * averages, and the same declarationNote/free-text/recommendation fields the old form submitted.
 * If the interview has no question set yet, offers to assign one (from the generic sets) before
 * scoring can begin, rather than falling back to the old form.
 */
export default function InterviewScoreCapture({ interview, onSuccess, onCancel }: InterviewScoreCaptureProps) {
  const { user } = useAuth();
  const { toast } = useToast();

  const [questionSet, setQuestionSet] = useState<InterviewQuestionSet | null>(null);
  const [genericSets, setGenericSets] = useState<InterviewQuestionSet[]>([]);
  const [assigningSetId, setAssigningSetId] = useState('');
  const [loading, setLoading] = useState(true);
  const [assigning, setAssigning] = useState(false);
  const [submitting, setSubmitting] = useState(false);

  const [scores, setScores] = useState<Record<string, { score: number; note: string }>>({});
  const [sectionAverages, setSectionAverages] = useState<Partial<Record<InterviewQuestionCategory, SectionAverage>>>({});

  const [declarationNote, setDeclarationNote] = useState('');
  const [overallImpression, setOverallImpression] = useState('');
  const [nextSteps, setNextSteps] = useState('');
  const [candidateQuestions, setCandidateQuestions] = useState('');
  const [interviewerNotes, setInterviewerNotes] = useState('');
  const [recommendation, setRecommendation] = useState('');
  const [error, setError] = useState<string | null>(null);

  const load = useCallback(async () => {
    setLoading(true);
    try {
      if (interview.questionSetId) {
        const set = await interviewQuestionBankService.getSet(interview.questionSetId);
        setQuestionSet(set);
        if (set) {
          const [existingScores, averages] = await Promise.all([
            interviewScoringService.getScores(String(interview.id)),
            interviewScoringService.getSectionAverages(String(interview.id)),
          ]);
          setSectionAverages(averages);
          const myExisting = existingScores.filter((s: InterviewQuestionScore) => s.panelistUserId === user?.id);
          if (myExisting.length > 0) {
            setScores(Object.fromEntries(
              myExisting.map((s) => [s.questionId, { score: s.score, note: s.note || '' }]),
            ));
          }
        }
      } else {
        const sets = await interviewQuestionBankService.getGenericSets();
        setGenericSets(sets);
      }
    } finally {
      setLoading(false);
    }
  }, [interview.id, interview.questionSetId, user?.id]);

  useEffect(() => {
    void load();
  }, [load]);

  const questionsBySection = useMemo(() => {
    const grouped: Partial<Record<InterviewQuestionCategory, typeof questionSet extends null ? never : InterviewQuestionSet['questions']>> = {};
    if (!questionSet) return grouped;
    for (const question of questionSet.questions) {
      (grouped[question.category] ??= []).push(question);
    }
    return grouped;
  }, [questionSet]);

  const handleAssignSet = async () => {
    if (!assigningSetId) return;
    setAssigning(true);
    try {
      const ok = await interviewScoringService.assignQuestionSet(String(interview.id), assigningSetId);
      if (ok) {
        const set = await interviewQuestionBankService.getSet(assigningSetId);
        setQuestionSet(set);
      } else {
        toast('Could not assign the question set', 'error');
      }
    } finally {
      setAssigning(false);
    }
  };

  const setQuestionScore = (questionId: string, score: number) => {
    setScores((prev) => ({ ...prev, [questionId]: { score, note: prev[questionId]?.note || '' } }));
  };

  const setQuestionNote = (questionId: string, note: string) => {
    setScores((prev) => ({ ...prev, [questionId]: { score: prev[questionId]?.score || 0, note } }));
  };

  const liveAverage = (category: InterviewQuestionCategory): string | null => {
    const questions = questionsBySection[category] || [];
    const answered = questions.map((q) => scores[q.id]?.score).filter((s): s is number => !!s && s > 0);
    if (answered.length === 0) return null;
    return (answered.reduce((sum, s) => sum + s, 0) / answered.length).toFixed(1);
  };

  const handleSubmit = async (event: React.FormEvent) => {
    event.preventDefault();
    if (!user?.id || !questionSet) return;
    if (!recommendation) {
      setError('Recommendation is required');
      return;
    }
    setError(null);
    setSubmitting(true);
    try {
      const scoreInputs = Object.entries(scores)
        .filter(([, v]) => v.score > 0)
        .map(([questionId, v]) => ({ questionId, score: v.score, note: v.note || undefined }));

      const scoresOk = await interviewScoringService.submitScores(String(interview.id), user.id, scoreInputs);
      if (!scoresOk) {
        setError('Failed to save scores');
        return;
      }

      const params = new URLSearchParams({
        feedback: overallImpression || 'Scored against the structured question set',
        recommendation,
        submittedBy: user.id,
      });
      const displayName = user?.name || user?.email || '';
      if (displayName) params.append('interviewerName', displayName);
      if (overallImpression) params.append('overallImpression', overallImpression);
      if (nextSteps) params.append('nextSteps', nextSteps);
      if (candidateQuestions) params.append('candidateQuestions', candidateQuestions);
      if (interviewerNotes) params.append('interviewerNotes', interviewerNotes);
      if (declarationNote) params.append('declarationNote', declarationNote);

      const response = await apiFetch(`/api/interviews/${interview.id}/feedback`, {
        method: 'POST',
        headers: { 'Content-Type': 'application/x-www-form-urlencoded' },
        body: params.toString(),
      });

      if (response.ok) {
        toast('Scores and feedback submitted successfully', 'success');
        onSuccess?.(interview.id);
      } else {
        const errorData = await response.json().catch(() => null);
        setError(errorData?.message || 'Failed to submit feedback');
        toast('Failed to submit feedback', 'error');
      }
    } finally {
      setSubmitting(false);
    }
  };

  if (loading) {
    return <div className="max-w-4xl mx-auto p-6 text-sm text-muted-foreground">Loading…</div>;
  }

  if (!questionSet) {
    return (
      <div className="max-w-4xl mx-auto bg-card rounded-card border border-border shadow-md p-6 space-y-4">
        <h2 className="text-lg font-bold text-foreground">Assign a question set before scoring</h2>
        <p className="text-sm text-muted-foreground">
          This interview has no structured question set assigned yet.
        </p>
        <div className="flex gap-2">
          <select
            value={assigningSetId}
            onChange={(e) => setAssigningSetId(e.target.value)}
            className="form-input flex-1"
          >
            <option value="">-- Select a question set --</option>
            {genericSets.map((set) => (
              <option key={set.id} value={set.id}>{set.title}</option>
            ))}
          </select>
          <button
            type="button"
            onClick={handleAssignSet}
            disabled={assigning || !assigningSetId}
            className="btn-cta disabled:opacity-50"
          >
            {assigning ? 'Assigning…' : 'Assign'}
          </button>
        </div>
      </div>
    );
  }

  return (
    // The form spans both columns so the rail's Submit still submits it. Questions keep a readable
    // measure on the left instead of stretching to the viewport; the rail uses the width that was
    // previously empty for the things worth seeing while scoring a long set.
    <form onSubmit={handleSubmit} className="max-w-[1600px] mx-auto">
      <div className="grid grid-cols-1 lg:grid-cols-[minmax(0,1fr)_21rem] gap-6 items-start">
        <div className="bg-card rounded-card border border-border shadow-md min-w-0">
          <div className="px-6 py-4 border-b border-border">
            <h2 className="text-2xl font-bold text-foreground">Submit Your Scores</h2>
          </div>

          <div className="p-6 space-y-8">
            {error && (
              <div className="p-4 bg-destructive/10 border border-destructive/30 text-destructive rounded-control">
                {error}
              </div>
            )}

          <AttachedGuideLink documentId={interview.interviewGuideDocumentId} />

          <div>
            <label className="block text-sm font-medium text-foreground mb-1">
              Anything to declare before this interview?
            </label>
            <textarea
              value={declarationNote}
              onChange={(e) => setDeclarationNote(e.target.value)}
              rows={2}
              className="w-full p-3 border border-border rounded-control bg-card"
              placeholder="e.g. family connection, business interest — leave blank if nothing to declare"
            />
          </div>

          {(Object.keys(questionsBySection) as InterviewQuestionCategory[]).map((category) => (
            <div key={category}>
              <h3 className="text-lg font-medium text-foreground mb-3">{SECTION_LABELS[category]}</h3>
              <div className="space-y-4">
                {(questionsBySection[category] || []).map((question) => (
                  <div key={question.id} className="p-4 rounded-control bg-muted/50">
                    <p className="text-sm font-medium text-foreground">
                      {question.text}
                      {question.essential && <span className="ml-2 text-xs text-accent-pink">Essential</span>}
                    </p>
                    {question.competencyName && (
                      <p className="text-xs text-muted-foreground mt-0.5">{question.competencyName}</p>
                    )}
                    <div className="flex items-center gap-1 mt-2">
                      {[1, 2, 3, 4, 5].map((star) => (
                        <button
                          key={star}
                          type="button"
                          onClick={() => setQuestionScore(question.id, star)}
                          aria-label={`Score ${star} out of 5`}
                          className={`text-2xl hover:scale-110 transition-transform ${
                            star <= (scores[question.id]?.score || 0) ? 'text-yellow-400' : 'text-muted'
                          }`}
                        >
                          ★
                        </button>
                      ))}
                      <span className="ml-2 text-sm text-muted-foreground">
                        {scores[question.id]?.score ? `${scores[question.id].score}/5` : 'Not scored'}
                      </span>
                    </div>
                    <textarea
                      value={scores[question.id]?.note || ''}
                      onChange={(e) => setQuestionNote(question.id, e.target.value)}
                      rows={2}
                      className="w-full mt-2 p-2 text-sm border border-border rounded-control bg-card"
                      placeholder="Note (optional)"
                    />
                  </div>
                ))}
              </div>
            </div>
          ))}

          <div>
            <label className="block text-sm font-medium text-foreground mb-1">Overall Impression</label>
            <textarea
              value={overallImpression}
              onChange={(e) => setOverallImpression(e.target.value)}
              rows={3}
              className="w-full p-3 border border-border rounded-control bg-card"
            />
          </div>

          <div>
            <label className="block text-sm font-medium text-foreground mb-1">Recommended Next Steps</label>
            <textarea
              value={nextSteps}
              onChange={(e) => setNextSteps(e.target.value)}
              rows={3}
              className="w-full p-3 border border-border rounded-control bg-card"
            />
          </div>

          <div>
            <label className="block text-sm font-medium text-foreground mb-1">Candidate Questions & Engagement</label>
            <textarea
              value={candidateQuestions}
              onChange={(e) => setCandidateQuestions(e.target.value)}
              rows={3}
              className="w-full p-3 border border-border rounded-control bg-card"
            />
          </div>

          <div>
            <label className="block text-sm font-medium text-foreground mb-1">Private Interviewer Notes</label>
            <textarea
              value={interviewerNotes}
              onChange={(e) => setInterviewerNotes(e.target.value)}
              rows={3}
              className="w-full p-3 border border-border rounded-control bg-card"
            />
            <p className="text-sm text-muted-foreground mt-1">These notes are internal and not shared with the candidate.</p>
          </div>

          </div>
        </div>

        <aside className="lg:sticky lg:top-4 space-y-4 min-w-0">
          <div className="bg-card rounded-card border border-border shadow-md p-4">
            <p className="text-[10px] font-semibold uppercase tracking-[0.05em] text-muted-foreground">Interview</p>
            <p className="text-sm font-medium text-foreground mt-0.5">{interview.title}</p>
            <p className="text-sm text-muted-foreground mt-2">
              {interview.application?.applicant
                ? `${interview.application.applicant.name} ${interview.application.applicant.surname}`
                : 'Candidate'}
            </p>
            {interview.application?.jobPosting?.title && (
              <p className="text-xs text-muted-foreground">{interview.application.jobPosting.title}</p>
            )}
            <p className="text-xs text-muted-foreground mt-2 pt-2 border-t border-border">
              {questionSet.title}
            </p>
          </div>

          <div className="bg-card rounded-card border border-border shadow-md p-4">
            <p className="text-[10px] font-semibold uppercase tracking-[0.05em] text-muted-foreground mb-2">
              Section averages
            </p>
            <div className="space-y-2">
              {(Object.keys(questionsBySection) as InterviewQuestionCategory[]).map((category) => (
                <div key={category} className="text-sm">
                  <div className="flex items-baseline justify-between gap-2">
                    <span className="text-foreground">{SECTION_LABELS[category]}</span>
                    <span className="font-semibold tabular-nums text-foreground">
                      {liveAverage(category) ? `${liveAverage(category)}/5` : '—'}
                    </span>
                  </div>
                  {sectionAverages[category] && (
                    <p className="text-xs text-muted-foreground">
                      Panel {sectionAverages[category]!.average.toFixed(1)}/5 · {sectionAverages[category]!.confidenceNote}
                    </p>
                  )}
                </div>
              ))}
            </div>
          </div>

          <fieldset className="bg-card rounded-card border border-border shadow-md p-4">
            <legend className="text-[10px] font-semibold uppercase tracking-[0.05em] text-muted-foreground px-1">
              Recommendation *
            </legend>
            <div className="space-y-2 mt-1">
              {RECOMMENDATIONS.map((rec) => (
                <label key={rec.value} className="flex items-center text-sm">
                  <input
                    type="radio"
                    name="recommendation"
                    value={rec.value}
                    checked={recommendation === rec.value}
                    onChange={(e) => setRecommendation(e.target.value)}
                    className="mr-2.5"
                  />
                  <span className={`font-medium ${rec.color}`}>{rec.label}</span>
                </label>
              ))}
            </div>
          </fieldset>

          <RescheduleRequestPanel interviewId={String(interview.id)} />

          <div className="flex flex-col gap-2">
            <button
              type="submit"
              disabled={submitting}
              className="px-6 py-2 bg-cta text-cta-foreground rounded-full border border-cta-border hover:bg-cta-hover disabled:opacity-50 font-semibold"
            >
              {submitting ? 'Submitting…' : 'Submit Scores & Feedback'}
            </button>
            {onCancel && (
              <button type="button" onClick={onCancel} className="px-6 py-2 border border-border text-foreground rounded-control hover:bg-accent">
                Cancel
              </button>
            )}
          </div>
        </aside>
      </div>
    </form>
  );
}
