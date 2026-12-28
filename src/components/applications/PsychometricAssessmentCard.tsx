'use client';

import React, { useCallback, useEffect, useState } from 'react';
import Link from 'next/link';
import StatusCard, { BadgeTone, StatusRowState } from '@/components/verification/StatusCard';
import { consentRequestService, ConsentRequest } from '@/services/consentRequestService';
import {
  psychometricAssessmentService,
  PsychometricAssessment,
  PsychometricAssessmentStatus,
} from '@/services/psychometricAssessmentService';

interface PsychometricAssessmentCardProps {
  applicationId: number | string;
  readOnly?: boolean;
}

const BADGE: Record<PsychometricAssessmentStatus, { label: string; tone: BadgeTone }> = {
  PENDING_CONSENT: { label: 'Pending consent', tone: 'wait' },
  SCHEDULED: { label: 'Scheduled', tone: 'wait' },
  IN_PROGRESS: { label: 'In progress', tone: 'wait' },
  COMPLETED: { label: 'Completed', tone: 'ok' },
  CANCELLED: { label: 'Cancelled', tone: 'block' },
};

function formatShortDate(iso: string): string {
  return new Date(iso).toLocaleDateString('en-ZA', { day: 'numeric', month: 'short' });
}

function consentRow(consent: ConsentRequest | undefined): { state: StatusRowState; stateLabel: string } {
  if (!consent) return { state: 'idle', stateLabel: 'Not requested' };
  switch (consent.status) {
    case 'SIGNED':
    case 'MANUALLY_COMPLETED':
      return { state: 'done', stateLabel: 'Completed' };
    case 'SENT':
      return { state: 'wait', stateLabel: 'Awaiting signature' };
    case 'AWAITING_MANUAL':
      return { state: 'wait', stateLabel: 'Awaiting manual signature' };
    case 'DECLINED':
      return { state: 'blocked', stateLabel: 'Declined' };
    case 'VOIDED':
      return { state: 'blocked', stateLabel: 'Voided' };
    case 'EXPIRED':
      return { state: 'blocked', stateLabel: 'Expired' };
    default:
      return { state: 'idle', stateLabel: 'Not sent yet' };
  }
}

function assessmentRow(assessment: PsychometricAssessment | undefined): { state: StatusRowState; stateLabel: string } {
  if (!assessment) return { state: 'idle', stateLabel: 'Not requested' };
  switch (assessment.status) {
    case 'PENDING_CONSENT':
      return { state: 'idle', stateLabel: 'Blocked — awaiting consent' };
    case 'SCHEDULED':
      return {
        state: 'wait',
        stateLabel: assessment.scheduledAt ? `Scheduled — ${formatShortDate(assessment.scheduledAt)}` : 'Scheduled',
      };
    case 'IN_PROGRESS':
      return { state: 'wait', stateLabel: 'In progress' };
    case 'COMPLETED':
      return { state: 'done', stateLabel: 'Completed' };
    case 'CANCELLED':
      return { state: 'blocked', stateLabel: 'Cancelled' };
    default:
      return { state: 'idle', stateLabel: 'Not yet' };
  }
}

export default function PsychometricAssessmentCard({ applicationId, readOnly = false }: PsychometricAssessmentCardProps) {
  const [consents, setConsents] = useState<ConsentRequest[]>([]);
  const [assessments, setAssessments] = useState<PsychometricAssessment[]>([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const [actionLoading, setActionLoading] = useState(false);
  const [scheduledAt, setScheduledAt] = useState('');
  const [reportFile, setReportFile] = useState<File | null>(null);
  const [recommendation, setRecommendation] = useState('');

  const load = useCallback(async () => {
    setLoading(true);
    setError(null);
    try {
      const [consentList, assessmentList] = await Promise.all([
        consentRequestService.getConsentsForApplication(String(applicationId)),
        psychometricAssessmentService.getForApplication(String(applicationId)),
      ]);
      setConsents(consentList);
      setAssessments(assessmentList);
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Could not load the psychometric assessment.');
    } finally {
      setLoading(false);
    }
  }, [applicationId]);

  useEffect(() => {
    load();
  }, [load]);

  const latestConsent = consents.find((c) => c.consentType === 'PSYCHOMETRIC_ASSESSMENT');
  const latestAssessment = assessments[0];
  const consentSigned = latestConsent?.status === 'SIGNED' || latestConsent?.status === 'MANUALLY_COMPLETED';

  const runAction = async (action: () => Promise<PsychometricAssessment>) => {
    setActionLoading(true);
    setError(null);
    try {
      await action();
      await load();
    } catch (err) {
      setError(err instanceof Error ? err.message : 'That action could not be completed.');
    } finally {
      setActionLoading(false);
    }
  };

  const handleRequest = () =>
    runAction(() => psychometricAssessmentService.request(String(applicationId), latestConsent?.id));
  const handleSchedule = () => {
    if (!scheduledAt || !latestAssessment) return;
    runAction(() => psychometricAssessmentService.schedule(latestAssessment.id, scheduledAt));
  };
  const handleStart = () => latestAssessment && runAction(() => psychometricAssessmentService.start(latestAssessment.id));
  const handleComplete = () => {
    if (!reportFile || !recommendation.trim() || !latestAssessment) return;
    runAction(() => psychometricAssessmentService.complete(latestAssessment.id, reportFile, recommendation.trim()));
  };
  const handleCancel = () =>
    latestAssessment && runAction(() => psychometricAssessmentService.cancel(latestAssessment.id, 'Cancelled by staff'));

  const rows = [
    { key: 'consent', label: 'Consent signed', ...consentRow(latestConsent) },
    { key: 'assessment', label: 'Assessment', ...assessmentRow(latestAssessment) },
    {
      key: 'report',
      label: 'Report & recommendation',
      state: (latestAssessment?.status === 'COMPLETED' ? 'done' : 'idle') as StatusRowState,
      stateLabel: latestAssessment?.status === 'COMPLETED' ? 'Filed' : 'Not yet',
    },
  ];

  /*
   * Every outline button below takes its resting ink from --cta-on-surface, not --cta-foreground.
   * The latter is the ink for sitting ON the gold fill and stays navy in dark mode, so at rest
   * these were navy on a navy card and read as empty outlines — Arthur hit this on "Request
   * Assessment", but all four states of this flow had it. See globals.css:93 and `.btn-primary`.
   */
  let action: React.ReactNode = null;
  if (!readOnly && !loading) {
    if (!latestAssessment) {
      action = (
        <button
          onClick={handleRequest}
          disabled={actionLoading}
          className="w-full rounded-full border-2 border-cta bg-transparent py-2 text-center text-xs font-semibold uppercase tracking-wider text-cta-on-surface transition-colors hover:bg-cta hover:text-cta-foreground disabled:opacity-50"
        >
          Request Assessment
        </button>
      );
    } else if (latestAssessment.status === 'PENDING_CONSENT' && !consentSigned) {
      action = (
        <Link
          href={`/applications/${applicationId}`}
          className="block w-full rounded-full border-2 border-dashed border-muted-foreground bg-transparent py-2 text-center text-xs font-semibold uppercase tracking-wider text-muted-foreground transition-colors hover:border-cta hover:text-cta-on-surface"
        >
          Manage Consent to Proceed
        </Link>
      );
    } else if (latestAssessment.status === 'PENDING_CONSENT' || latestAssessment.status === 'SCHEDULED') {
      action = (
        <div className="space-y-2">
          {latestAssessment.status !== 'SCHEDULED' && (
            <>
              <input
                type="datetime-local"
                value={scheduledAt}
                onChange={(e) => setScheduledAt(e.target.value)}
                className="w-full rounded-control border border-border px-3 py-1.5 text-xs"
              />
              <button
                onClick={handleSchedule}
                disabled={actionLoading || !scheduledAt}
                className="w-full rounded-full border-2 border-cta bg-transparent py-2 text-center text-xs font-semibold uppercase tracking-wider text-cta-on-surface transition-colors hover:bg-cta hover:text-cta-foreground disabled:opacity-50"
              >
                Schedule
              </button>
            </>
          )}
          {latestAssessment.status === 'SCHEDULED' && (
            <button
              onClick={handleStart}
              disabled={actionLoading}
              className="w-full rounded-full border-2 border-cta bg-transparent py-2 text-center text-xs font-semibold uppercase tracking-wider text-cta-on-surface transition-colors hover:bg-cta hover:text-cta-foreground disabled:opacity-50"
            >
              Start Assessment
            </button>
          )}
          <button
            onClick={handleCancel}
            disabled={actionLoading}
            className="w-full text-center text-[0.65rem] font-semibold uppercase tracking-wider text-muted-foreground hover:text-red-600"
          >
            Cancel Assessment
          </button>
        </div>
      );
    } else if (latestAssessment.status === 'IN_PROGRESS') {
      action = (
        <div className="space-y-2">
          <input
            type="file"
            onChange={(e) => setReportFile(e.target.files?.[0] ?? null)}
            className="w-full text-xs"
          />
          <textarea
            value={recommendation}
            onChange={(e) => setRecommendation(e.target.value)}
            placeholder="Recommendation"
            rows={2}
            className="w-full rounded-control border border-border px-3 py-1.5 text-xs"
          />
          <button
            onClick={handleComplete}
            disabled={actionLoading || !reportFile || !recommendation.trim()}
            className="w-full rounded-full border-2 border-cta bg-transparent py-2 text-center text-xs font-semibold uppercase tracking-wider text-cta-on-surface transition-colors hover:bg-cta hover:text-cta-foreground disabled:opacity-50"
          >
            Complete Assessment
          </button>
          <button
            onClick={handleCancel}
            disabled={actionLoading}
            className="w-full text-center text-[0.65rem] font-semibold uppercase tracking-wider text-muted-foreground hover:text-red-600"
          >
            Cancel Assessment
          </button>
        </div>
      );
    }
  }

  return (
    <div className="space-y-2">
      <StatusCard
        icon={<span aria-hidden="true">◎</span>}
        title="Psychometric assessment"
        subtitle="Consent-gated"
        badge={latestAssessment ? BADGE[latestAssessment.status] : undefined}
        rows={rows}
        action={action}
        emptyState={loading ? <p className="text-xs text-muted-foreground">Loading…</p> : undefined}
      />
      {error && <p className="text-xs text-red-600">{error}</p>}
    </div>
  );
}
