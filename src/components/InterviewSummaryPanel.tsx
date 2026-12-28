'use client';

import { useAuth } from '@/contexts/AuthContext';
import { isHrAdministrator } from '@/config/permissions';
import React, { useState, useEffect, useCallback } from 'react';
import { apiFetch } from '@/lib/api-fetch';
import { formatEnumValue } from '@/utils/enumLabels';
import StatusPill from '@/components/StatusPill';
import ConfirmDialog from '@/components/ConfirmDialog';
import InterviewScoreCapture from '@/components/InterviewScoreCapture';
import { interviewScoringService, SectionAverage } from '@/services/interviewScoringService';
import type { InterviewQuestionCategory } from '@/services/interviewQuestionBankService';
import { interviewReportService } from '@/services/interviewReportService';
import { useToast } from '@/components/Toast';
import {
  CalendarIcon,
  ClockIcon,
  UserIcon,
  VideoCameraIcon,
  PhoneIcon,
  MapPinIcon,
  LinkIcon,
  PlusIcon,
  PlayIcon,
  CheckCircleIcon,
  XCircleIcon,
  ArrowPathIcon,
  ChatBubbleBottomCenterTextIcon,
  ChevronDownIcon,
  DocumentArrowDownIcon,
  NoSymbolIcon,
} from '@heroicons/react/24/outline';
import { StarIcon as StarIconSolid } from '@heroicons/react/24/solid';

interface InterviewData {
  id: number;
  title: string;
  type: string;
  typeDisplayName?: string;
  round: string;
  roundDisplayName?: string;
  status: string;
  statusDisplayName?: string;
  scheduledAt: string;
  durationMinutes: number;
  location?: string;
  meetingLink?: string;
  phoneNumber?: string;
  meetingRoom?: string;
  interviewerName?: string;
  interviewerId?: number;
  additionalInterviewers?: string;
  feedback?: string;
  rating?: number;
  communicationSkills?: number;
  technicalSkills?: number;
  culturalFit?: number;
  recommendation?: string;
  rescheduledFrom?: string;
  rescheduleCount?: number;
  completedAt?: string;
  cancelledAt?: string;
  cancellationReason?: string;
  feedbacks?: FeedbackData[];
  // Register #90's structured per-question scoring (InterviewScoreCapture) is a parallel path to
  // the feedback fields above, not a replacement — an interview scored this way still gets a
  // companion InterviewFeedback row (for recommendation/free text), but its communicationSkills/
  // technicalSkills/culturalFit are never populated. These real scores only exist under their own
  // question-scores endpoints, keyed by this questionSetId.
  questionSetId?: string;
  sectionAverages?: Partial<Record<InterviewQuestionCategory, SectionAverage>>;
  application?: any;
  /**
   * The backend's own authoritative start window — `Interview.canBeStarted()` requires
   * `status == SCHEDULED` and now being between 15 minutes before the slot and 30 minutes after
   * it ends — and `InterviewService.startInterview` refuses with "Interview cannot be started at
   * this time" outside it. The Start button below mirrors this exactly rather than its own
   * looser status-only check, so it never offers an action the backend is about to refuse.
   */
  canBeStarted?: boolean;
  /**
   * Register #131: the backend's own gate — still awaiting attendance, and the slot has at least
   * been due to start. Read rather than recomputed, so the button cannot offer something the API
   * will refuse.
   */
  canBeMarkedNoShow?: boolean;
}

interface FeedbackData {
  id: number;
  submittedBy: string;
  interviewerName?: string;
  feedback: string;
  rating?: number;
  communicationSkills?: number;
  technicalSkills?: number;
  culturalFit?: number;
  recommendation: string;
  submittedAt: string;
}

interface InterviewSummaryPanelProps {
  applicationId: string;
  candidateName: string;
  jobTitle: string;
  onSchedule?: () => void;
  /**
   * Register #106: the interview the reader actually came here for, from the new
   * `/interviews/{id}` details page — pre-expanded, rather than landing on the collapsed
   * accordion row for every interview this application has ever had.
   *
   * <p>Typed loosely on purpose: `InterviewData.id` below is declared `number` but the API
   * actually returns a UUID string (same disagreement `queue.ts` already documents) — a caller
   * passing `Number(realId)` here would silently get `NaN` and nothing would ever match.
   */
  focusInterviewId?: number | string;
}

const TYPE_ICONS: Record<string, React.ElementType> = {
  PHONE: PhoneIcon,
  VIDEO: VideoCameraIcon,
  IN_PERSON: MapPinIcon,
  PANEL: UserIcon,
  TECHNICAL: CheckCircleIcon,
  BEHAVIOURAL: ChatBubbleBottomCenterTextIcon,
  COMPETENCY: CheckCircleIcon,
  GROUP: UserIcon,
  PRESENTATION: ChatBubbleBottomCenterTextIcon,
  CASE_STUDY: ChatBubbleBottomCenterTextIcon,
};

const CATEGORY_LABELS: Record<InterviewQuestionCategory, string> = {
  TECHNICAL: 'Technical',
  BEHAVIOURAL: 'Behavioural',
  MOTIVATIONAL: 'Motivational Fit',
};

const RECOMMENDATION_CONFIG: Record<string, { label: string; color: string }> = {
  HIRE: { label: 'Hire', color: 'text-green-700 bg-green-50 border-green-200' },
  STRONG_HIRE: { label: 'Strong Hire', color: 'text-green-800 bg-green-100 border-green-300' },
  CONSIDER: { label: 'Consider', color: 'text-yellow-700 bg-yellow-50 border-yellow-200' },
  REJECT: { label: 'Reject', color: 'text-red-700 bg-red-50 border-red-200' },
  STRONG_REJECT: { label: 'Strong Reject', color: 'text-red-800 bg-red-100 border-red-300' },
  ANOTHER_ROUND: { label: 'Another Round', color: 'text-amber-700 bg-amber-50 border-amber-200' },
  ON_HOLD: { label: 'On Hold', color: 'text-gray-700 bg-gray-50 border-gray-200' },
  SECOND_OPINION: { label: 'Second Opinion', color: 'text-purple-700 bg-purple-50 border-purple-200' },
};

function formatInterviewDate(dateStr: string): string {
  const date = new Date(dateStr);
  const now = new Date();
  const diffMs = date.getTime() - now.getTime();
  const diffDays = Math.floor(diffMs / (1000 * 60 * 60 * 24));

  const timeStr = date.toLocaleTimeString('en-ZA', { hour: '2-digit', minute: '2-digit' });
  const dateFormatted = date.toLocaleDateString('en-ZA', { day: 'numeric', month: 'short' });

  if (diffDays === 0) return `Today ${timeStr}`;
  if (diffDays === 1) return `Tomorrow ${timeStr}`;
  if (diffDays === -1) return `Yesterday ${timeStr}`;
  if (diffDays < -1) return `${dateFormatted} ${timeStr} (${Math.abs(diffDays)}d ago)`;
  if (diffDays <= 7) return `${dateFormatted} ${timeStr} (in ${diffDays}d)`;
  return `${dateFormatted} ${timeStr}`;
}

function SkillBar({ label, value }: { label: string; value: number }) {
  if (!value) return null;
  return (
    <div className="flex items-center gap-2 text-xs">
      <span className="w-24 text-muted-foreground truncate">{label}</span>
      <div className="flex-1 h-1.5 bg-gray-200 rounded-full overflow-hidden">
        <div
          className="h-full bg-gold-500 rounded-full transition-all"
          style={{ width: `${(value / 5) * 100}%` }}
        />
      </div>
      <span className="w-6 text-right font-medium text-foreground">{value}/5</span>
    </div>
  );
}

export default function InterviewSummaryPanel({
  applicationId,
  candidateName,
  jobTitle,
  onSchedule,
  focusInterviewId,
}: InterviewSummaryPanelProps) {
  const { user } = useAuth();
  const { toast } = useToast();
  // Books and moves interviews; the panel runs and scores them.
  const conducts = !isHrAdministrator(user?.role);
  // Register #131: who may end a candidacy, as opposed to merely recording what happened at the
  // interview. Mirrors the roles PipelineController admits for a rejection — interviewers report,
  // coordinators decide, and an HR Administrator decides nothing about a candidate.
  const mayEndCandidacy = ['ADMIN', 'HR_MANAGER', 'RECRUITER', 'HIRING_MANAGER'].includes(user?.role ?? '');
  const [interviews, setInterviews] = useState<InterviewData[]>([]);
  const [loading, setLoading] = useState(true);
  const [actionLoading, setActionLoading] = useState<string | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [expandedId, setExpandedId] = useState<number | string | null>(focusInterviewId ?? null);
  const [feedbackInterviewId, setFeedbackInterviewId] = useState<number | null>(null);
  const [downloadingReportId, setDownloadingReportId] = useState<number | null>(null);
  const [rescheduleId, setRescheduleId] = useState<number | null>(null);
  const [rescheduleDate, setRescheduleDate] = useState('');
  const [rescheduleReason, setRescheduleReason] = useState('');
  // Register #131: the id awaiting a no-show confirmation. See the dialog at the foot of this file.
  const [noShowId, setNoShowId] = useState<number | null>(null);
  // Register #131: ending the candidacy is the *second* decision, taken separately. See below.
  const [endingCandidacy, setEndingCandidacy] = useState(false);
  const [cancelId, setCancelId] = useState<number | null>(null);
  const [cancelReason, setCancelReason] = useState('');

  const loadInterviews = useCallback(async () => {
    try {
      const response = await apiFetch(`/api/interviews/application/${applicationId}`);
      if (!response.ok) return;
      const data = await response.json();
      const items = Array.isArray(data) ? data : data.content || [];
      // Sort: scheduled/in-progress first, then by date desc
      items.sort((a: InterviewData, b: InterviewData) => {
        const activeStatuses = ['SCHEDULED', 'RESCHEDULED', 'IN_PROGRESS'];
        const aActive = activeStatuses.includes(a.status) ? 0 : 1;
        const bActive = activeStatuses.includes(b.status) ? 0 : 1;
        if (aActive !== bActive) return aActive - bActive;
        return new Date(b.scheduledAt).getTime() - new Date(a.scheduledAt).getTime();
      });
      setInterviews(items);

      // Load feedbacks for completed interviews
      for (const interview of items) {
        if (interview.status === 'COMPLETED' && !interview.feedbacks) {
          apiFetch(`/api/interviews/${interview.id}/feedbacks`)
            .then(res => res.ok ? res.json() : [])
            .then(feedbacks => {
              setInterviews(prev => prev.map(iv =>
                iv.id === interview.id ? { ...iv, feedbacks: Array.isArray(feedbacks) ? feedbacks : [] } : iv
              ));
            })
            .catch(() => {});
        }
        // Register #90's structured per-question scores live outside InterviewFeedback entirely
        // (see the comment on InterviewData.sectionAverages) — without this fetch, an interview
        // scored via InterviewScoreCapture would show no scores here at all, real as they are.
        if (interview.status === 'COMPLETED' && interview.questionSetId && !interview.sectionAverages) {
          interviewScoringService.getSectionAverages(String(interview.id)).then(sectionAverages => {
            setInterviews(prev => prev.map(iv =>
              iv.id === interview.id ? { ...iv, sectionAverages } : iv
            ));
          }).catch(() => {});
        }
      }
    } catch {
      // Gracefully handle — interviews may not exist yet
    } finally {
      setLoading(false);
    }
  }, [applicationId]);

  useEffect(() => {
    loadInterviews();
  }, [loadInterviews]);

  // Every action below is a plain @RequestParam endpoint, not @RequestBody — none of them read a
  // JSON body at all, so `params` is always sent as a query string.
  const doAction = async (label: string, url: string, params?: Record<string, string>) => {
    setActionLoading(label);
    setError(null);
    try {
      const query = params ? `?${new URLSearchParams(params).toString()}` : '';
      const response = await apiFetch(`${url}${query}`, { method: 'POST' });
      if (!response.ok) {
        const text = await response.text();
        throw new Error(text || `HTTP ${response.status}`);
      }
      await loadInterviews();
    } catch (err: any) {
      setError(err.message || 'Action failed');
    } finally {
      setActionLoading(null);
    }
  };

  const handleReschedule = async (interviewId: number) => {
    if (!rescheduleDate) return;
    await doAction(`reschedule-${interviewId}`, `/api/interviews/${interviewId}/reschedule`, {
      newScheduledAt: rescheduleDate,
      // Register #126: this was `rescheduleReason || 'Rescheduled'`. Found by the
      // noFabricatedReasons tripwire rather than by the audit that opened the register — the same
      // defect as cancel, two lines away, and missed on the read-through. Rescheduling emails both
      // the candidate and the whole panel (register #118), so the literal was stated to all of them
      // as the reason their interview moved.
      reason: rescheduleReason.trim(),
      rescheduledBy: user?.id ?? '',
    });
    setRescheduleId(null);
    setRescheduleDate('');
    setRescheduleReason('');
  };

  const handleCancel = async (interviewId: number) => {
    await doAction(`cancel-${interviewId}`, `/api/interviews/${interviewId}/cancel`, {
      // Register #126: this used to be `cancelReason || 'Cancelled'`. A blank box became a
      // literal that is persisted as cancellationReason and sent to the candidate and the whole
      // panel as the stated reason the interview was called off. The button below is now disabled
      // until the box has something in it, so there is nothing left to default to.
      reason: cancelReason.trim(),
      cancelledBy: user?.id ?? '',
    });
    setCancelId(null);
    setCancelReason('');
  };

  // Register #104: the same branded PDF the bulk Interviews report (register #103) produces,
  // scoped to just this one interview — right from the Application page its scores are already
  // shown on, instead of only the whole-date-range report on the Reports page.
  const handleDownloadReport = async (interviewId: number) => {
    setDownloadingReportId(interviewId);
    try {
      await interviewReportService.downloadInterviewReportPdf(String(interviewId));
    } catch {
      toast('Could not download that interview’s report. Try again.', 'error');
    } finally {
      setDownloadingReportId(null);
    }
  };

  // Aggregate feedback across all completed interviews. communicationSkills/technicalSkills/
  // culturalFit/rating are only ever populated by the legacy InterviewFeedbackForm — the
  // structured InterviewScoreCapture path (see InterviewData.sectionAverages) submits a companion
  // feedback row with none of these set. Averaging with `|| 0` would count every structured-only
  // submission as a genuine zero, silently dragging a real legacy score down; only average a field
  // over the submissions that actually set it, and omit it (not show 0) when none did.
  const avgOf = (fbs: FeedbackData[], field: keyof Pick<FeedbackData, 'rating' | 'communicationSkills' | 'technicalSkills' | 'culturalFit'>) => {
    const values = fbs.map(f => f[field]).filter((v): v is number => v != null && v > 0);
    return values.length > 0 ? { average: values.reduce((s, v) => s + v, 0) / values.length, count: values.length } : null;
  };
  const feedbackRollup = interviews
    .filter(iv => iv.status === 'COMPLETED' && iv.feedbacks && iv.feedbacks.length > 0)
    .map(iv => {
      const fbs = iv.feedbacks!;
      const recommendations = fbs.map(f => f.recommendation).filter(Boolean);
      return {
        interviewId: iv.id,
        round: iv.round,
        roundDisplayName: iv.roundDisplayName || formatEnumValue(iv.round),
        rating: avgOf(fbs, 'rating'),
        comm: avgOf(fbs, 'communicationSkills'),
        tech: avgOf(fbs, 'technicalSkills'),
        culture: avgOf(fbs, 'culturalFit'),
        recommendations,
        feedbackCount: fbs.length,
      };
    });

  // Register #90's real per-question scores, kept as their own rollup rather than forced into the
  // legacy Communication/Technical/Cultural-Fit taxonomy above — TECHNICAL/BEHAVIOURAL/MOTIVATIONAL
  // categories don't map 1:1 onto those three fields, so blending them would misrepresent both.
  const structuredRollup = interviews.filter(
    iv => iv.status === 'COMPLETED' && iv.questionSetId && iv.sectionAverages && Object.keys(iv.sectionAverages).length > 0,
  );
  const structuredCategoryAverage = (category: InterviewQuestionCategory): { average: number; count: number } | null => {
    let sum = 0;
    let count = 0;
    for (const iv of structuredRollup) {
      const sa = iv.sectionAverages?.[category];
      if (sa) {
        sum += sa.average * sa.scoredCount;
        count += sa.scoredCount;
      }
    }
    return count > 0 ? { average: sum / count, count } : null;
  };

  // Find next scheduled interview for card preview
  const nextScheduled = interviews.find(iv => ['SCHEDULED', 'RESCHEDULED'].includes(iv.status));
  const awaitingFeedback = interviews.filter(iv => iv.status === 'COMPLETED' && (!iv.feedbacks || iv.feedbacks.length === 0));

  if (loading) {
    return (
      <div className="flex items-center gap-2 text-sm text-gray-500 py-4">
        <div className="animate-spin rounded-full h-4 w-4 border-b-2 border-gold-500" />
        Loading interviews...
      </div>
    );
  }

  return (
    <div className="border border-border rounded-control">
      {/* Header */}
      <div className="flex items-center justify-between px-5 py-4 border-b border-border bg-card">
        <div className="flex items-center gap-3">
          <CalendarIcon className="w-5 h-5 text-muted-foreground" />
          <div>
            <span className="text-sm font-semibold text-foreground">
              Interviews ({interviews.length})
            </span>
            {nextScheduled && (
              <p className="text-xs text-muted-foreground">
                Next: {formatInterviewDate(nextScheduled.scheduledAt)}
              </p>
            )}
          </div>
        </div>
        {onSchedule && (
          <button
            onClick={onSchedule}
            className="inline-flex items-center gap-1.5 px-3 py-1.5 bg-cta text-cta-foreground text-xs font-medium rounded-full hover:opacity-90 transition-opacity"
          >
            <PlusIcon className="w-3.5 h-3.5" />
            Schedule Interview
          </button>
        )}
      </div>

      {error && (
        <div className="px-5 py-3 bg-red-50 border-b border-red-200 text-red-700 text-sm">
          {error}
        </div>
      )}

      {/* Feedback Roll-up (if any completed interviews with feedback) */}
      {feedbackRollup.length > 0 && (
        <div className="px-5 py-4 border-b border-border">
          <h4 className="text-xs font-medium uppercase tracking-[0.05em] text-muted-foreground mb-3">
            Feedback Summary Across Rounds
          </h4>
          <div className="space-y-3">
            {/* Overall skill averages — legacy InterviewFeedbackForm submissions only */}
            {(() => {
              const weighted = (field: 'rating' | 'comm' | 'tech' | 'culture') => {
                let sum = 0;
                let count = 0;
                for (const r of feedbackRollup) {
                  const agg = r[field];
                  if (agg) {
                    sum += agg.average * agg.count;
                    count += agg.count;
                  }
                }
                return count > 0 ? Math.round((sum / count) * 10) / 10 : 0;
              };
              return (
                <div className="space-y-1.5">
                  <SkillBar label="Communication" value={weighted('comm')} />
                  <SkillBar label="Technical" value={weighted('tech')} />
                  <SkillBar label="Cultural Fit" value={weighted('culture')} />
                </div>
              );
            })()}

            {/* Structured question-set scores — register #90, kept separate from the legacy
                Communication/Technical/Cultural-Fit bars above; see structuredCategoryAverage. */}
            {structuredRollup.length > 0 && (
              <div className="space-y-1.5">
                <h5 className="text-[10px] font-semibold uppercase tracking-[0.05em] text-muted-foreground">
                  Structured Question Scores
                </h5>
                {(['TECHNICAL', 'BEHAVIOURAL', 'MOTIVATIONAL'] as InterviewQuestionCategory[]).map(category => {
                  const agg = structuredCategoryAverage(category);
                  if (!agg) return null;
                  return (
                    <SkillBar
                      key={category}
                      label={CATEGORY_LABELS[category]}
                      value={Math.round(agg.average * 10) / 10}
                    />
                  );
                })}
              </div>
            )}

            {/* Recommendation trend per round */}
            <div className="mt-3 space-y-1.5">
              {feedbackRollup.map(r => (
                <div key={r.interviewId} className="flex items-center gap-2 text-xs">
                  <span className="w-28 text-muted-foreground truncate">{r.roundDisplayName}</span>
                  <div className="flex items-center gap-1 flex-wrap">
                    {r.recommendations.map((rec, i) => {
                      const config = RECOMMENDATION_CONFIG[rec] || { label: formatEnumValue(rec), color: 'text-gray-700 bg-gray-50 border-gray-200' };
                      return (
                        <span key={i} className={`inline-flex items-center px-1.5 py-0.5 rounded text-[10px] font-medium border ${config.color}`}>
                          {config.label}
                        </span>
                      );
                    })}
                  </div>
                  <span className="text-muted-foreground ml-auto">
                    {r.rating && (
                      <span className="inline-flex items-center gap-0.5">
                        <StarIconSolid className="w-3 h-3 text-yellow-400" />
                        {Math.round(r.rating.average * 10) / 10}
                      </span>
                    )}
                  </span>
                </div>
              ))}
            </div>

            {/* Red flags */}
            {feedbackRollup.some(r => r.recommendations.some(rec => ['REJECT', 'STRONG_REJECT'].includes(rec))) && (
              <div className="mt-2 px-3 py-2 bg-red-50 border border-red-200 rounded-control text-xs text-red-700">
                <XCircleIcon className="w-3.5 h-3.5 inline mr-1" />
                One or more interviewers recommended against hiring. Review feedback before progressing.
              </div>
            )}
          </div>
        </div>
      )}

      {/* Awaiting feedback alert */}
      {awaitingFeedback.length > 0 && (
        <div className="px-5 py-3 bg-amber-50 border-b border-amber-200 text-amber-800 text-xs">
          <ChatBubbleBottomCenterTextIcon className="w-3.5 h-3.5 inline mr-1" />
          {awaitingFeedback.length} completed interview{awaitingFeedback.length > 1 ? 's' : ''} awaiting feedback
        </div>
      )}

      {/* Interview List */}
      <div className="divide-y divide-border">
        {interviews.length === 0 ? (
          <div className="px-5 py-8 text-center">
            <CalendarIcon className="w-10 h-10 text-gray-300 mx-auto mb-3" />
            <p className="text-sm text-gray-500">No interviews scheduled yet.</p>
          </div>
        ) : (
          interviews.map(interview => {
            const TypeIcon = TYPE_ICONS[interview.type] || CalendarIcon;
            const isExpanded = expandedId === interview.id;
            const isActive = ['SCHEDULED', 'RESCHEDULED'].includes(interview.status);
            const isInProgress = interview.status === 'IN_PROGRESS';
            const isCompleted = interview.status === 'COMPLETED';
            const isCancelled = interview.status === 'CANCELLED';
            const isNoShow = interview.status === 'NO_SHOW';
            const feedbacks = interview.feedbacks || [];

            return (
              <div key={interview.id} className={`px-5 py-3 ${isCancelled ? 'opacity-60' : ''}`}>
                {/* Interview Header Row */}
                <div className="flex items-center justify-between">
                  <button
                    onClick={() => setExpandedId(isExpanded ? null : interview.id)}
                    className="flex items-center gap-2.5 text-left flex-1 min-w-0"
                  >
                    <ChevronDownIcon className={`w-4 h-4 text-muted-foreground flex-shrink-0 transition-transform ${isExpanded ? 'rotate-180' : ''}`} />
                    <TypeIcon className="w-4 h-4 text-muted-foreground flex-shrink-0" />
                    <div className="min-w-0">
                      <div className="flex items-center gap-2">
                        <span className="text-sm font-medium text-foreground truncate">
                          {interview.title || `${formatEnumValue(interview.round)} - ${formatEnumValue(interview.type)}`}
                        </span>
                        <StatusPill value={interview.status} domain="interviewStatus" size="sm" />
                      </div>
                      <div className="flex items-center gap-3 text-xs text-muted-foreground mt-0.5">
                        <span className="flex items-center gap-1">
                          <ClockIcon className="w-3 h-3" />
                          {formatInterviewDate(interview.scheduledAt)}
                        </span>
                        <span>{interview.durationMinutes}min</span>
                        {interview.interviewerName && (
                          <span className="flex items-center gap-1">
                            <UserIcon className="w-3 h-3" />
                            {interview.interviewerName}
                          </span>
                        )}
                      </div>
                    </div>
                  </button>

                  {/* Quick Actions */}
                  <div className="flex items-center gap-1.5 flex-shrink-0 ml-2">
                    {conducts && interview.canBeStarted && (
                      <button
                        onClick={() => doAction(`start-${interview.id}`, `/api/interviews/${interview.id}/start`, {
                          startedBy: user?.id ?? '',
                        })}
                        disabled={actionLoading !== null}
                        className="inline-flex items-center gap-1 px-2 py-1 text-[10px] font-medium rounded bg-green-50 text-green-700 border border-green-200 hover:bg-green-100 disabled:opacity-50"
                        title="Start Interview"
                      >
                        <PlayIcon className="w-3 h-3" />
                        Start
                      </button>
                    )}
                    {/*
                      Register #131: not gated on `conducts`. HR_ADMINISTRATOR does not conduct
                      interviews but does schedule them, and the backend admits it here for the same
                      reason it admits it on cancel and reschedule — chasing attendance on a booking
                      it made is the same job.
                    */}
                    {interview.canBeMarkedNoShow && (
                      <button
                        onClick={() => setNoShowId(interview.id)}
                        disabled={actionLoading !== null}
                        className="inline-flex items-center gap-1 px-2 py-1 text-[10px] font-medium rounded bg-red-50 text-red-700 border border-red-200 hover:bg-red-100 disabled:opacity-50"
                        title="Record that the candidate did not attend"
                      >
                        <NoSymbolIcon className="w-3 h-3" />
                        Didn&apos;t attend
                      </button>
                    )}
                    {/*
                      Register #131: the second decision, and deliberately a second button. A missed
                      interview is not an automatic rejection — a candidate may be given another
                      date — so ending the candidacy is never a side effect of recording the
                      absence. Coordinators only: an interviewer reports, they do not decide.
                    */}
                    {isNoShow && mayEndCandidacy && (
                      <button
                        onClick={() => setEndingCandidacy(true)}
                        disabled={actionLoading !== null}
                        className="inline-flex items-center gap-1 px-2 py-1 text-[10px] font-medium rounded bg-red-600 text-white border border-red-600 hover:bg-red-700 disabled:opacity-50"
                        title="End this candidacy because the candidate did not attend"
                      >
                        <XCircleIcon className="w-3 h-3" />
                        End candidacy
                      </button>
                    )}
                    {conducts && isInProgress && (
                      <button
                        onClick={() => doAction(`complete-${interview.id}`, `/api/interviews/${interview.id}/complete`, {
                          completedBy: user?.id ?? '',
                        })}
                        disabled={actionLoading !== null}
                        className="inline-flex items-center gap-1 px-2 py-1 text-[10px] font-medium rounded bg-blue-50 text-blue-700 border border-blue-200 hover:bg-blue-100 disabled:opacity-50"
                        title="Complete Interview"
                      >
                        <CheckCircleIcon className="w-3 h-3" />
                        Complete
                      </button>
                    )}
                    {conducts && isCompleted && feedbacks.length === 0 && (
                      <button
                        onClick={() => setFeedbackInterviewId(feedbackInterviewId === interview.id ? null : interview.id)}
                        className="inline-flex items-center gap-1 px-2 py-1 text-[10px] font-medium rounded bg-amber-50 text-amber-700 border border-amber-200 hover:bg-amber-100"
                      >
                        <ChatBubbleBottomCenterTextIcon className="w-3 h-3" />
                        Give Feedback
                      </button>
                    )}
                  </div>
                </div>

                {/* Expanded Details */}
                {isExpanded && (
                  <div className="mt-3 ml-6 space-y-3">
                    {/* Location / Link details */}
                    <div className="flex flex-wrap gap-3 text-xs text-muted-foreground">
                      {interview.meetingLink && (
                        <a href={interview.meetingLink} target="_blank" rel="noopener noreferrer" className="inline-flex items-center gap-1 text-primary hover:underline">
                          <LinkIcon className="w-3 h-3" />
                          Join Meeting
                        </a>
                      )}
                      {interview.location && (
                        <span className="flex items-center gap-1">
                          <MapPinIcon className="w-3 h-3" />
                          {interview.location}
                        </span>
                      )}
                      {interview.meetingRoom && (
                        <span className="flex items-center gap-1">
                          <MapPinIcon className="w-3 h-3" />
                          Room: {interview.meetingRoom}
                        </span>
                      )}
                      {interview.phoneNumber && (
                        <span className="flex items-center gap-1">
                          <PhoneIcon className="w-3 h-3" />
                          {interview.phoneNumber}
                        </span>
                      )}
                      {interview.rescheduleCount && interview.rescheduleCount > 0 && (
                        <span className="flex items-center gap-1 text-amber-600">
                          <ArrowPathIcon className="w-3 h-3" />
                          Rescheduled {interview.rescheduleCount}x
                        </span>
                      )}
                    </div>

                    {/* Round & Type pills */}
                    <div className="flex items-center gap-2">
                      <StatusPill value={interview.round} domain="interviewRound" size="sm" />
                      <StatusPill value={interview.type} domain="interviewType" size="sm" />
                    </div>

                    {/* Cancellation reason */}
                    {isCancelled && interview.cancellationReason && (
                      <div className="text-xs text-red-600 bg-red-50 rounded-control px-3 py-2">
                        Cancelled: {interview.cancellationReason}
                      </div>
                    )}

                    {/* Register #90's real per-question scores for this interview specifically —
                        the companion feedback row below never carries these, so without this
                        block they'd be invisible here despite existing in the database. */}
                    {isCompleted && interview.questionSetId && interview.sectionAverages && Object.keys(interview.sectionAverages).length > 0 && (
                      <div className="bg-gray-50 rounded-control p-3 space-y-1.5">
                        <h5 className="text-xs font-medium uppercase tracking-[0.05em] text-muted-foreground">
                          Question Scores
                        </h5>
                        {(['TECHNICAL', 'BEHAVIOURAL', 'MOTIVATIONAL'] as InterviewQuestionCategory[]).map(category => {
                          const sa = interview.sectionAverages?.[category];
                          if (!sa) return null;
                          return (
                            <div key={category} className="flex items-center gap-2 text-xs">
                              <span className="w-28 text-muted-foreground truncate">{CATEGORY_LABELS[category]}</span>
                              <div className="flex-1 h-1.5 bg-gray-200 rounded-full overflow-hidden">
                                <div
                                  className="h-full bg-gold-500 rounded-full transition-all"
                                  style={{ width: `${(sa.average / 5) * 100}%` }}
                                />
                              </div>
                              <span className="w-6 text-right font-medium text-foreground">{Math.round(sa.average * 10) / 10}/5</span>
                              <span className="text-[10px] text-muted-foreground shrink-0">{sa.confidenceNote}</span>
                            </div>
                          );
                        })}
                      </div>
                    )}

                    {/* Feedback display for completed interviews */}
                    {isCompleted && feedbacks.length > 0 && (
                      <div className="space-y-2">
                        <h5 className="text-xs font-medium uppercase tracking-[0.05em] text-muted-foreground">
                          Feedback ({feedbacks.length})
                        </h5>
                        {feedbacks.map(fb => {
                          const recConfig = RECOMMENDATION_CONFIG[fb.recommendation] || { label: formatEnumValue(fb.recommendation), color: 'text-gray-700 bg-gray-50 border-gray-200' };
                          return (
                            <div key={fb.id} className="bg-gray-50 rounded-control p-3 text-sm space-y-2">
                              <div className="flex items-center justify-between">
                                <span className="font-medium text-foreground text-xs">{fb.interviewerName || `User #${fb.submittedBy}`}</span>
                                <div className="flex items-center gap-2">
                                  {fb.rating && fb.rating > 0 && (
                                    <span className="inline-flex items-center gap-0.5 text-xs">
                                      <StarIconSolid className="w-3 h-3 text-yellow-400" />
                                      {fb.rating}/5
                                    </span>
                                  )}
                                  <span className={`inline-flex items-center px-1.5 py-0.5 rounded text-[10px] font-medium border ${recConfig.color}`}>
                                    {recConfig.label}
                                  </span>
                                </div>
                              </div>
                              <p className="text-xs text-gray-700">{fb.feedback}</p>
                              <div className="space-y-1">
                                <SkillBar label="Communication" value={fb.communicationSkills || 0} />
                                <SkillBar label="Technical" value={fb.technicalSkills || 0} />
                                <SkillBar label="Cultural Fit" value={fb.culturalFit || 0} />
                              </div>
                            </div>
                          );
                        })}
                      </div>
                    )}

                    {/* Register #104: anything worth downloading means either legacy feedback or
                        real structured scores exist — matches the two display blocks above. */}
                    {isCompleted && (feedbacks.length > 0 || (interview.questionSetId && interview.sectionAverages && Object.keys(interview.sectionAverages).length > 0)) && (
                      <button
                        type="button"
                        onClick={() => handleDownloadReport(interview.id)}
                        disabled={downloadingReportId !== null}
                        className="inline-flex items-center gap-1.5 text-xs font-semibold text-primary hover:text-primary/80 disabled:opacity-50 disabled:cursor-not-allowed"
                      >
                        <DocumentArrowDownIcon className="w-3.5 h-3.5" />
                        {downloadingReportId === interview.id ? 'Generating...' : 'Download PDF'}
                      </button>
                    )}

                    {/* Action forms */}
                    {isActive && (
                      <div className="flex gap-2">
                        <button
                          onClick={() => setRescheduleId(rescheduleId === interview.id ? null : interview.id)}
                          className="inline-flex items-center gap-1 px-2 py-1 text-[10px] font-medium rounded border border-border text-foreground hover:bg-gray-50"
                        >
                          <ArrowPathIcon className="w-3 h-3" />
                          Reschedule
                        </button>
                        <button
                          onClick={() => setCancelId(cancelId === interview.id ? null : interview.id)}
                          className="inline-flex items-center gap-1 px-2 py-1 text-[10px] font-medium rounded border border-red-200 text-red-600 hover:bg-red-50"
                        >
                          <XCircleIcon className="w-3 h-3" />
                          Cancel
                        </button>
                      </div>
                    )}

                    {/* Reschedule form */}
                    {rescheduleId === interview.id && (
                      <div className="bg-gray-50 rounded-control p-3 space-y-2">
                        <label className="block text-xs font-medium text-gray-700">New Date & Time</label>
                        <input
                          type="datetime-local"
                          value={rescheduleDate}
                          onChange={e => setRescheduleDate(e.target.value)}
                          className="w-full px-3 py-1.5 border border-border rounded-control text-sm focus:ring-2 focus:ring-gold-500/60"
                        />
                        <input
                          type="text"
                          value={rescheduleReason}
                          onChange={e => setRescheduleReason(e.target.value)}
                          placeholder="Reason for rescheduling (required)"
                          required
                          aria-required
                          className="w-full px-3 py-1.5 border border-border rounded-control text-sm focus:ring-2 focus:ring-gold-500/60"
                        />
                        <div className="flex gap-2">
                          <button
                            onClick={() => handleReschedule(interview.id)}
                            disabled={!rescheduleDate || !rescheduleReason.trim() || actionLoading !== null}
                            className="px-3 py-1.5 bg-cta text-cta-foreground text-xs font-medium rounded-full hover:opacity-90 disabled:opacity-50"
                          >
                            {actionLoading === `reschedule-${interview.id}` ? 'Rescheduling...' : 'Confirm Reschedule'}
                          </button>
                          <button
                            onClick={() => { setRescheduleId(null); setRescheduleDate(''); setRescheduleReason(''); }}
                            className="px-3 py-1.5 border border-border text-foreground text-xs font-medium rounded-full hover:bg-gray-50"
                          >
                            Cancel
                          </button>
                        </div>
                      </div>
                    )}

                    {/* Cancel form */}
                    {cancelId === interview.id && (
                      <div className="bg-red-50 rounded-control p-3 space-y-2">
                        <input
                          type="text"
                          value={cancelReason}
                          onChange={e => setCancelReason(e.target.value)}
                          placeholder="Reason for cancellation (required)"
                          required
                          aria-required
                          className="w-full px-3 py-1.5 border border-red-200 rounded-control text-sm focus:ring-2 focus:ring-red-500/60"
                        />
                        <div className="flex gap-2">
                          <button
                            onClick={() => handleCancel(interview.id)}
                            disabled={actionLoading !== null || !cancelReason.trim()}
                            className="px-3 py-1.5 bg-red-600 text-white text-xs font-medium rounded-full hover:bg-red-700 disabled:opacity-50"
                          >
                            {actionLoading === `cancel-${interview.id}` ? 'Cancelling...' : 'Confirm Cancel'}
                          </button>
                          <button
                            onClick={() => { setCancelId(null); setCancelReason(''); }}
                            className="px-3 py-1.5 border border-border text-foreground text-xs font-medium rounded-full hover:bg-gray-50"
                          >
                            Keep
                          </button>
                        </div>
                      </div>
                    )}
                  </div>
                )}

                {/* Inline Feedback Form — register #99: retired the four-generic-star-slider
                    InterviewFeedbackForm here too; this call site never had the questionSetId
                    branch interviews/page.tsx had, so it was always offering the legacy form even
                    for interviews already scored against a real question set. */}
                {feedbackInterviewId === interview.id && (
                  <div className="mt-3 ml-6 border border-border rounded-control">
                    <InterviewScoreCapture
                      interview={{
                        id: interview.id,
                        title: interview.title,
                        questionSetId: interview.questionSetId,
                        application: interview.application || {
                          id: Number(applicationId),
                          applicant: { id: 0, name: candidateName, surname: '', email: '' },
                          jobPosting: { id: 0, title: jobTitle, department: '' },
                        },
                      }}
                      onSuccess={() => {
                        setFeedbackInterviewId(null);
                        loadInterviews();
                      }}
                      onCancel={() => setFeedbackInterviewId(null)}
                    />
                  </div>
                )}
              </div>
            );
          })
        )}
      </div>

      {/*
        Register #131 — the first confirmation in the suite with no reason field.
        `ConfirmDialog` already supported this by omitting `reasonLabel`; every destructive action
        register #126 touched happened to need a required reason, so the shape had never been used.
        Arthur's call, and the right one: this records an observation of fact, so there is nothing
        to explain. Ending the candidacy because of it is a rejection, taken separately, and that
        has required a reason since #126.

        The dialog says the candidate is emailed because they are — Arthur's decision of 28 Dec,
        reversing the default #131 shipped with. Worth stating here rather than leaving the reader
        to find out: the person clicking this is the one who has to live with the message landing.
      */}
      <ConfirmDialog
        open={noShowId !== null}
        title="Record that the candidate did not attend"
        message="This marks the interview as a no-show. The candidate is emailed and whoever booked it is notified. Their application stays exactly where it is — ending it is a separate decision."
        confirmLabel={actionLoading === `no-show-${noShowId}` ? 'Recording…' : 'They did not attend'}
        cancelLabel="Keep"
        variant="danger"
        onConfirm={() => {
          const id = noShowId;
          setNoShowId(null);
          if (id !== null) {
            void doAction(`no-show-${id}`, `/api/interviews/${id}/no-show`, {
              markedBy: user?.id ?? '',
            });
          }
        }}
        onCancel={() => setNoShowId(null)}
      />

      {/*
        Register #131 — the other half, and the contrast is the point. This one *does* require a
        reason, because it is a rejection, and every rejection has carried one since register #126.
        It routes through `POST /api/pipeline/applications/{id}/reject` with
        `rejectionStage=NO_SHOW`, an endpoint that has existed and been properly gated since the
        pipeline was built and had never had a single caller — which is why it still asked the
        client to assert who was rejecting. That is fixed in the same change.
      */}
      <ConfirmDialog
        open={endingCandidacy}
        title="End this candidacy"
        message={`${candidateName} will be rejected at the "No Show" stage, which is how the board distinguishes a candidate who never came from one who was turned down. This cannot be undone.`}
        confirmLabel="End candidacy"
        variant="danger"
        reasonLabel="Reason"
        reasonRequired
        reasonPlaceholder="e.g. Did not attend and did not respond to two follow-ups"
        onConfirm={(reason) => {
          setEndingCandidacy(false);
          if (!reason) return;
          void doAction('end-candidacy', `/api/pipeline/applications/${applicationId}/reject`, {
            rejectionStage: 'NO_SHOW',
            reason,
          });
        }}
        onCancel={() => setEndingCandidacy(false)}
      />
    </div>
  );
}
