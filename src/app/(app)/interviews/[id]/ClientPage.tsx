'use client';

import React, { useEffect, useMemo, useState } from 'react';
import { usePathname, useRouter } from 'next/navigation';
import Link from 'next/link';
import { ArrowLeftIcon, ExclamationTriangleIcon, CalendarIcon, UserIcon } from '@heroicons/react/24/outline';
import { apiFetch } from '@/lib/api-fetch';
import PageWrapper from '@/components/PageWrapper';
import EmptyState from '@/components/EmptyState';
import IdentityBand from '@/components/record/IdentityBand';
import StatusPill from '@/components/StatusPill';
import InterviewSummaryPanel from '@/components/InterviewSummaryPanel';
import { getEnumLabel } from '@/utils/enumLabels';

interface InterviewDetail {
  id: string;
  title?: string;
  type: string;
  round: string;
  status: string;
  scheduledAt?: string;
  durationMinutes?: number;
  location?: string;
  meetingLink?: string;
  meetingRoom?: string;
  phoneNumber?: string;
  interviewerId?: string;
  applicationId?: string;
  candidateName?: string;
  application?: {
    id: string;
    applicant?: { name?: string; surname?: string };
    jobPosting?: { title?: string };
  };
}

interface InterviewerRow {
  id: string | number;
  name: string;
}

function formatScheduledAt(scheduledAt?: string): string {
  if (!scheduledAt) return 'Not scheduled';
  const date = new Date(scheduledAt);
  if (Number.isNaN(date.getTime())) return 'Not scheduled';
  return date.toLocaleString('en-ZA', { day: 'numeric', month: 'short', year: 'numeric', hour: '2-digit', minute: '2-digit' });
}

/**
 * Register #106: the destination a list/calendar row click never had. Reuses InterviewSummaryPanel
 * (already carries scores, feedback, reschedule/cancel and the PDF download — see register #90,
 * #99, #103, #104) rather than re-building the same actions on a second surface, pre-expanded to
 * this one interview via `focusInterviewId` instead of landing on its collapsed accordion row.
 */
export default function InterviewDetailPage() {
  // Static export: see the identical note in applications/[id]/ClientPage.tsx — this page is
  // pre-rendered once with a placeholder id, so useParams() would read that build-time value on a
  // hard load. The real id comes off the URL instead.
  const pathname = usePathname();
  const router = useRouter();
  const interviewId = useMemo(() => {
    const parts = pathname.split('/').filter(Boolean);
    return parts.length >= 2 ? parts[1] : '';
  }, [pathname]);

  const [interview, setInterview] = useState<InterviewDetail | null>(null);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const [interviewerName, setInterviewerName] = useState<string | null>(null);

  useEffect(() => {
    if (!interviewId) return;
    let cancelled = false;
    setLoading(true);
    setError(null);
    apiFetch(`/api/interviews/${interviewId}`)
      .then(async (response) => {
        if (cancelled) return;
        if (!response.ok) {
          setError(response.status === 404 ? 'This interview could not be found.' : 'Failed to load this interview.');
          return;
        }
        setInterview(await response.json());
      })
      .catch(() => {
        if (!cancelled) setError('Failed to load this interview. Please check your connection.');
      })
      .finally(() => {
        if (!cancelled) setLoading(false);
      });
    return () => {
      cancelled = true;
    };
  }, [interviewId]);

  // interviewerId resolves to a user, not a name the interview record carries — Interview.
  // interviewerName exists as a field but nothing in the backend ever sets it (register #103
  // found the same gap for the reports export), so it comes from the same roster the scheduling
  // wizard already uses to populate its own interviewer picker.
  useEffect(() => {
    if (!interview?.interviewerId) return;
    let cancelled = false;
    apiFetch('/api/auth/interviewers')
      .then((response) => (response.ok ? response.json() : []))
      .then((rows: InterviewerRow[]) => {
        if (cancelled) return;
        const match = rows.find((row) => String(row.id) === String(interview.interviewerId));
        if (match) setInterviewerName(match.name);
      })
      .catch(() => {});
    return () => {
      cancelled = true;
    };
  }, [interview?.interviewerId]);

  const headerActions = (
    <Link href="/interviews">
      <button className="inline-flex items-center px-3 py-2 border border-border rounded-full text-sm text-muted-foreground hover:bg-accent transition-colors">
        <ArrowLeftIcon className="w-4 h-4 mr-1.5" />
        Back to Interviews
      </button>
    </Link>
  );

  if (loading) {
    return (
      <PageWrapper>
        <IdentityBand
          eyebrow="Interview record"
          parent={{ label: 'Interviews', href: '/interviews' }}
          title="Interview"
          subtitle="Loading..."
          actions={headerActions}
        />
        <div className="flex items-center justify-center py-16">
          <div className="animate-spin rounded-full h-8 w-8 border-b-2 border-accent-gold" />
        </div>
      </PageWrapper>
    );
  }

  if (error || !interview) {
    return (
      <PageWrapper>
        <IdentityBand
          eyebrow="Interview record"
          parent={{ label: 'Interviews', href: '/interviews' }}
          title="Interview Not Found"
          actions={headerActions}
        />
        <EmptyState
          icon={ExclamationTriangleIcon}
          title="Interview Not Found"
          description={error || "The interview you're looking for doesn't exist or you don't have access to it."}
          action={{ label: 'Back to Interviews', onClick: () => router.push('/interviews') }}
        />
      </PageWrapper>
    );
  }

  const candidateName = (
    `${interview.application?.applicant?.name ?? ''} ${interview.application?.applicant?.surname ?? ''}`.trim()
    || interview.candidateName
    || 'Unknown Candidate'
  );
  const jobTitle = interview.application?.jobPosting?.title ?? '';

  return (
    <PageWrapper>
      <div className="space-y-4">
        <IdentityBand
          eyebrow="Interview record"
          parent={{ label: 'Interviews', href: '/interviews' }}
          title={candidateName}
          actions={headerActions}
          subtitle={
            <>
              {[jobTitle, getEnumLabel('interviewRound', interview.round), getEnumLabel('interviewType', interview.type)]
                .filter(Boolean)
                .join(' · ')}
            </>
          }
          figures={[{ label: 'Status', value: getEnumLabel('interviewStatus', interview.status) }]}
        />

        <div className="enterprise-card px-5 py-4 flex flex-wrap items-center gap-x-6 gap-y-2">
          <span className="inline-flex items-center gap-1.5 text-sm text-foreground">
            <CalendarIcon className="w-4 h-4 text-muted-foreground" />
            {formatScheduledAt(interview.scheduledAt)}
            {typeof interview.durationMinutes === 'number' && ` (${interview.durationMinutes} min)`}
          </span>
          {interviewerName && (
            <span className="inline-flex items-center gap-1.5 text-sm text-foreground">
              <UserIcon className="w-4 h-4 text-muted-foreground" />
              Interviewer: {interviewerName}
            </span>
          )}
          <StatusPill value={interview.round} domain="interviewRound" size="sm" />
          <StatusPill value={interview.type} domain="interviewType" size="sm" />
        </div>

        {interview.application?.id && (
          <InterviewSummaryPanel
            applicationId={interview.application.id}
            candidateName={candidateName}
            jobTitle={jobTitle}
            focusInterviewId={interview.id}
          />
        )}
      </div>
    </PageWrapper>
  );
}
