'use client';

import BackgroundChecksPanel from '@/components/applications/BackgroundChecksPanel';
import { isHrAdministrator } from '@/config/permissions';
import React, { useState, useEffect, useMemo, useCallback } from 'react';
import { usePathname, useRouter } from 'next/navigation';
import Link from 'next/link';
import { useAuth } from '@/contexts/AuthContext';
import { apiFetch, refusalMessage } from '@/lib/api-fetch';
import PageWrapper from '@/components/PageWrapper';
import EmptyState from '@/components/EmptyState';
import ConfirmDialog from '@/components/ConfirmDialog';
import MarkDuplicateDialog from '@/components/applications/MarkDuplicateDialog';
import VerificationReportDownload from '@/components/VerificationReportDownload';
import ShortlistButton from '@/components/ShortlistButton';
import ScreeningNotesPanel from '@/components/ScreeningNotesPanel';
import InterviewSummaryPanel from '@/components/InterviewSummaryPanel';
import OfferSummaryPanel from '@/components/OfferSummaryPanel';
import ConsentRequestPanel from '@/components/ConsentRequestPanel';
import ReferenceCheckPanel from '@/components/ReferenceCheckPanel';
import AiCandidatePanel from '@/components/ai/AiCandidatePanel';
import AuditLogViewer from '@/components/AuditLogViewer';
import { formatRelativeTime } from '@/components/chrome/notifications';
import IdentityBand from '@/components/record/IdentityBand';
import DecisionBar, {
  PrimaryAction,
  SecondaryAction,
  DestructiveAction,
} from '@/components/record/DecisionBar';
import StageRail from '@/components/record/StageRail';
import TermsGrid from '@/components/record/TermsGrid';
import { getEnumLabel } from '@/utils/enumLabels';
import { useToast } from '@/components/Toast';
import {
  ApplicationRecord,
  RecordAction,
  actionsFor,
  buildRail,
  decisionFor,
  hasEnded,
  isReversible,
  needsReason,
  narrative,
  narrativeFilled,
  stagePosition,
} from './record';
import {
  ArrowLeftIcon,
  ExclamationTriangleIcon,
  DocumentTextIcon,
  ArrowDownTrayIcon,
} from '@heroicons/react/24/outline';

interface DocumentInfo {
  id: string;
  filename: string;
  url: string;
  type: string;
  fileSizeFormatted?: string;
  uploadedAt?: string;
}

interface ApplicationDetail extends ApplicationRecord {
  applicantId?: string;
  applicantEmail?: string;
  jobAdId?: string;
  statusDisplayName?: string;
  withdrawnAt?: string;
  applicationDocuments?: DocumentInfo[];
  canBeWithdrawn?: boolean;
  /** Register #136: set only when this application was closed as a duplicate of another. */
  duplicateOfApplicationId?: string;
  /** Register #53 — undefined means nobody on staff has opened this record yet. */
  lastViewedAt?: string;
  lastViewedByName?: string;
}

function initialsOf(name?: string): string {
  if (!name) return '—';
  return name
    .split(' ')
    .filter(Boolean)
    .map((part) => part[0])
    .join('')
    .slice(0, 2)
    .toUpperCase();
}

function formatDate(value?: string): string | undefined {
  if (!value) return undefined;
  const date = new Date(value);
  if (Number.isNaN(date.getTime())) return undefined;
  return date.toLocaleDateString('en-ZA', { year: 'numeric', month: 'short', day: 'numeric' });
}

/** A measured duration, not an estimate — see the note on `timeline` above. */
function formatDuration(hours: number): string {
  if (hours < 24) return hours === 1 ? '1 hour' : `${hours} hours`;
  const days = Math.round(hours / 24);
  return days === 1 ? '1 day' : `${days} days`;
}

export default function ApplicationDetailPage() {
  // Static export: this page is pre-rendered once at build time with a placeholder id ("_" — see
  // generateStaticParams in page.tsx and the CloudFront "/applications/*" rewrite). useParams()
  // would read that build-time placeholder on a hard load, so the real id comes off the URL.
  const pathname = usePathname();
  const router = useRouter();
  const { isAuthenticated, isLoading, user } = useAuth();
  const { toast } = useToast();
  const applicationId = useMemo(() => {
    const parts = pathname.split('/').filter(Boolean);
    return parts.length >= 2 ? parts[1] : '';
  }, [pathname]);

  const [application, setApplication] = useState<ApplicationDetail | null>(null);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const [showAudit, setShowAudit] = useState(false);
  const [pendingAction, setPendingAction] = useState<RecordAction | null>(null);
  // Register #133: marking a duplicate is its own dialog — it needs the original chosen, not typed.
  const [markingDuplicate, setMarkingDuplicate] = useState(false);
  // Register #136: IDC decided a duplicate marking should be reversible. See the dialog below.
  const [undoingDuplicate, setUndoingDuplicate] = useState(false);
  const [working, setWorking] = useState(false);
  const [offer, setOffer] = useState<unknown>(null);
  /*
   * Offers exclude INTERVIEWER on the server, and an interviewer can now open a shared candidate
   * link. OfferSummaryPanel given a null offer says "no offer has been prepared", which would be a
   * false statement to someone simply not allowed to know. The section is withheld instead.
   */
  const OFFER_ROLES = ['ADMIN', 'HR_MANAGER', 'RECRUITER', 'HIRING_MANAGER', 'HR_ADMINISTRATOR'];
  const maySeeOffers = user?.role != null && OFFER_ROLES.includes(user.role);
  // Sees the candidate and runs the checks; stage, rating and notes belong to the recruiter.
  const supportsOnly = isHrAdministrator(user?.role);
  const [timeline, setTimeline] = useState<Array<{
    fromStage?: string; toStage?: string; createdAt?: string; performedBy?: string; reason?: string;
    /** Register #63/#74 — only present for transitions recorded from 20 Dec 2026 onward; there is
     *  no backfill, so older rows and the very first transition (no fromStage) have none. */
    durationInPreviousStageHours?: number;
  }>>([]);

  useEffect(() => {
    if (!isLoading && !isAuthenticated) {
      router.replace('/login');
    }
  }, [isLoading, isAuthenticated, router]);

  // This is the staff record. An applicant who reaches it (an old link, a bookmark, history) is
  // refused by every endpoint it reads, so the page showed only 403s. Their own view of the
  // application is My Applications, opened at this one.
  const isApplicant = user?.role === 'APPLICANT';
  useEffect(() => {
    if (isApplicant && applicationId) {
      router.replace(`/candidate/applications?application=${encodeURIComponent(applicationId)}`);
    }
  }, [isApplicant, applicationId, router]);

  const fetchApplication = useCallback(async () => {
    try {
      setLoading(true);
      setError(null);
      const response = await apiFetch(`/api/applications/${applicationId}`);
      if (!response.ok) {
        if (response.status === 404) {
          setError('Application not found');
          return;
        }
        throw new Error(`HTTP ${response.status}`);
      }
      setApplication(await response.json());
    } catch (err) {
      console.error('Error loading application:', err);
      setError(err instanceof Error ? err.message : 'Failed to load application');
    } finally {
      setLoading(false);
    }
  }, [applicationId]);

  useEffect(() => {
    if (!isAuthenticated || !applicationId || isApplicant) return;
    fetchApplication();
  }, [isAuthenticated, applicationId, isApplicant, fetchApplication]);

  // The offer and the transition history live behind their own endpoints. Both were reachable only
  // from the pipeline board's modal, which is why that modal was the real candidate record and this
  // page — the one with a URL — was the poorest of the three.
  useEffect(() => {
    if (!isAuthenticated || !applicationId || isApplicant) return;
    let cancelled = false;

    if (maySeeOffers) apiFetch(`/api/offers/applications/${applicationId}`)
      .then((res) => (res.ok ? res.json() : null))
      .then((data) => {
        if (cancelled || !data) return;
        setOffer(Array.isArray(data) ? data[0] ?? null : data);
      })
      .catch(() => {});

    apiFetch(`/api/pipeline/applications/${applicationId}/timeline`)
      .then((res) => (res.ok ? res.json() : []))
      .then((data) => {
        if (cancelled) return;
        const rows = Array.isArray(data) ? data : data?.content ?? [];
        setTimeline(
          rows.map((t: Record<string, unknown>) => ({
            fromStage: t.fromStage as string | undefined,
            toStage: t.toStage as string | undefined,
            createdAt: (t.createdAt as string | undefined) || (t.transitionDate as string | undefined),
            // Prefer the name. performedBy holds a user id, and putting that on screen is how a
            // UUID ends up where a person's name belongs.
            performedBy: (t.performedByName as string | undefined) || undefined,
            reason: (t.reason as string | undefined) || (t.notes as string | undefined) || undefined,
            // Real for transitions recorded from 20 Dec 2026 onward (register #63/#74) — absent on
            // older rows and on the first transition, which has no previous stage to measure.
            durationInPreviousStageHours:
              typeof t.durationInPreviousStageHours === 'number'
                ? t.durationInPreviousStageHours
                : undefined,
          })),
        );
      })
      .catch(() => {});

    return () => {
      cancelled = true;
    };
  }, [isAuthenticated, applicationId, isApplicant, maySeeOffers]);

  /**
   * Move the application to another status.
   *
   * <p>The page could previously only reject. The endpoint has always been generic; nothing but
   * the buttons was missing, and the transitions offered are the ones the API says are legal.
   */
  const runAction = async (action: RecordAction, reason?: string) => {
    if (!application) return;
    setWorking(true);
    try {
      // Register #126: `notes` is what ApplicationService stores as the rejection/withdrawal
      // reason. The page never sent it, so every terminal transition taken from here recorded
      // none — beneath a dialog that told the user the decision was final.
      const notes = reason?.trim()
        ? `&notes=${encodeURIComponent(reason.trim())}`
        : '';
      const response = await apiFetch(
        `/api/applications/${application.id}/status?status=${action.status}${notes}`,
        { method: 'PUT' },
      );
      if (!response.ok) throw new Error(await refusalMessage(response));
      toast(`${action.label} — done`, 'success');
      setPendingAction(null);
      fetchApplication();
    } catch (err) {
      // The API's own words. A refusal here is a rule the user needs to read, not a generic failure.
      toast(err instanceof Error ? err.message : 'Could not update this application', 'error');
    } finally {
      setWorking(false);
    }
  };

  const undoDuplicate = async (reason: string) => {
    if (!application) return;
    setWorking(true);
    try {
      const response = await apiFetch(
        `/api/pipeline/applications/${application.id}/reverse-duplicate?reason=${encodeURIComponent(reason)}`,
        { method: 'POST' },
      );
      if (!response.ok) throw new Error(await refusalMessage(response));
      toast('Duplicate marking undone', 'success');
      fetchApplication();
    } catch (err) {
      toast(err instanceof Error ? err.message : 'Could not undo the duplicate marking', 'error');
    } finally {
      setWorking(false);
    }
  };

  if (!isAuthenticated) return null;

  const headerActions = (
    <div className="flex items-center gap-2">
      {application && (
        <ShortlistButton applicationId={application.id} candidateName={application.applicantName} />
      )}
      <Link href="/applications">
        <button className="inline-flex items-center px-3 py-2 border border-border rounded-full text-sm text-muted-foreground hover:bg-accent transition-colors">
          <ArrowLeftIcon className="w-4 h-4 mr-1.5" />
          Back to Applications
        </button>
      </Link>
    </div>
  );

  if (loading) {
    return (
      <PageWrapper>
      <IdentityBand
        eyebrow="Application record"
          parent={{ label: 'Applications', href: '/applications' }}
        title="Application"
        subtitle="Loading..."
        actions={headerActions}
      />

        <div className="flex items-center justify-center py-16">
          <div className="animate-spin rounded-full h-8 w-8 border-b-2 border-accent-gold" />
        </div>
      </PageWrapper>
    );
  }

  if (error || !application) {
    return (
      <PageWrapper>
      <IdentityBand
        eyebrow="Application record"
          parent={{ label: 'Applications', href: '/applications' }}
        title="Application Not Found"
        actions={headerActions}
      />

        <EmptyState
          icon={ExclamationTriangleIcon}
          title="Application Not Found"
          description={
            error || "The application you're looking for doesn't exist or you don't have access to it."
          }
          action={{ label: 'Back to Applications', onClick: () => router.push('/applications') }}
        />
      </PageWrapper>
    );
  }

  const position = stagePosition(application.status);
  const decision = decisionFor(application);
  const actions = supportsOnly ? [] : actionsFor(application);
  const entries = narrative(application);
  const filled = narrativeFilled(entries);
  const documents = application.applicationDocuments ?? [];
  const ended = hasEnded(application.status);

  return (
    <PageWrapper>
<div className="space-y-4">
        <IdentityBand
          eyebrow="Application record"
          parent={{ label: 'Applications', href: '/applications' }}
          title={application.applicantName || 'Unknown candidate'}
          actions={headerActions}
          subtitle={
            <>
              {[application.jobTitle, application.department].filter(Boolean).join(' · ')}
              {application.applicationSource && <> · via {application.applicationSource}</>}
            </>
          }
          figures={[
            {
              label: 'Stage',
              // "Stopped" rather than a position: a rejected candidate is not at stage two of
              // five, and a progress figure would imply they are still moving.
              value: position ? `${position.index} of ${position.total}` : 'Stopped',
              tone: ended ? ('critical' as const) : undefined,
            },
            ...(typeof application.daysFromSubmission === 'number'
              ? [
                  {
                    label: 'In process',
                    value: `${application.daysFromSubmission} ${
                      application.daysFromSubmission === 1 ? 'day' : 'days'
                    }`,
                    tone:
                      !ended && application.daysFromSubmission >= 14
                        ? ('warning' as const)
                        : undefined,
                  },
                ]
              : []),
            {
              label: 'Last viewed',
              value: application.lastViewedAt
                ? `${application.lastViewedByName || 'Unknown'} · ${formatRelativeTime(new Date(application.lastViewedAt))}`
                : 'Not yet viewed',
            },
          ]}
        >
          <div className="mt-4 flex items-center gap-3">
            <div
              aria-hidden
              className="w-12 h-12 rounded-full bg-band-accent/20 text-band-accent grid place-items-center text-sm font-extrabold tracking-tight"
            >
              {initialsOf(application.applicantName)}
            </div>
            {/* The raw record address used to be displayed here with a Copy link button beside it.
                It put a truncated UUID on the most prominent band on the page to serve a sharing
                case nobody was using, so it was dropped — the browser's own address bar is the
                link. */}
          </div>
        </IdentityBand>

        {/*
          Register #126: the dialog is gated on whether the action can be undone, not on how the
          button is styled. It used to be gated on `intent === 'destructive'`, which only
          `REJECTED` carries — so "Record withdrawal" and "Record decline" ended a candidacy on a
          single click with no confirmation at all, and "Mark as hired" likewise. The page already
          knew: `isReversible` has listed all four terminal statuses the whole time, and was only
          ever consulted for the wording *inside* the dialog it never opened for three of them.
        */}
        <DecisionBar ask={decision.ask} why={decision.why} tone={decision.tone}>
          {actions.map((action) => {
            const confirmFirst = !isReversible(action.status);
            const onClick = confirmFirst
              ? () => setPendingAction(action)
              : () => runAction(action);

            return action.intent === 'primary' ? (
              <PrimaryAction key={action.status} onClick={onClick} disabled={working}>
                {action.label}
              </PrimaryAction>
            ) : action.intent === 'destructive' ? (
              <DestructiveAction key={action.status} onClick={onClick} disabled={working}>
                {action.label}
              </DestructiveAction>
            ) : (
              <SecondaryAction key={action.status} onClick={onClick} disabled={working}>
                {action.label}
              </SecondaryAction>
            );
          })}
          {/*
            Register #133: a duplicate is not one of `allowedTransitions` — those are status moves,
            and this is a status move *plus* a stage and a link to another record. It sits here
            rather than in that list because it is still an ending the user takes from this bar.
            Offered only while the candidacy is live; a duplicate of an already-ended application
            is not worth recording.
          */}
          {!ended && !supportsOnly && (
            <SecondaryAction onClick={() => setMarkingDuplicate(true)} disabled={working}>
              Mark as duplicate
            </SecondaryAction>
          )}
          {/*
            Register #136: the only reversible ending, on IDC's decision. Closing a duplicate
            follows an administrative judgement rather than an assessment one, so a mis-click ends a
            candidacy over a clerical error. ADMIN only, matching the endpoint — an ordinary
            rejection stays terminal.
          */}
          {application.duplicateOfApplicationId && user?.role === 'ADMIN' && (
            <SecondaryAction onClick={() => setUndoingDuplicate(true)} disabled={working}>
              Undo duplicate
            </SecondaryAction>
          )}
        </DecisionBar>

        <StageRail
          stages={buildRail(application)}
          footnote={
            <>
              Position only — <b className="font-bold text-foreground">see Activity below for how
              long each stage took.</b> Duration there is a real measurement, not an estimate, but
              only for stage changes recorded from 20 Dec 2026 onward; there is no backfill, so
              earlier history has none.
            </>
          }
        />

        <div className="grid grid-cols-1 lg:grid-cols-3 gap-4">
          <div className="lg:col-span-2 space-y-4">
          <div className="enterprise-card overflow-hidden">
            <div className="px-5 py-4 border-b border-border flex items-baseline justify-between gap-3">
              <h2 className="text-[0.8125rem] font-extrabold tracking-tight">The record so far</h2>
              <span className="text-xs text-muted-foreground">
                {filled} of {entries.length} stages have produced notes
              </span>
            </div>
            <div className="divide-y divide-border">
              {entries.map((entry) => (
                <div key={entry.stage} className="px-5 py-4">
                  <div className="flex items-baseline justify-between gap-3 mb-1.5">
                    <span className="text-[0.5625rem] font-extrabold uppercase tracking-[0.16em] text-muted-foreground">
                      {entry.stage}
                    </span>
                    {/* These stage narratives carry no author — they are free text on the
                        application. Notes added below are attributed, so over time the unattributed
                        ones age out of the record rather than being retrofitted. */}
                    <span className="text-xs text-muted-foreground">{entry.kind}</span>
                  </div>
                  {entry.body ? (
                    <p className="text-sm text-foreground whitespace-pre-wrap">{entry.body}</p>
                  ) : (
                    <p className="text-sm text-muted-foreground italic">{entry.absent}</p>
                  )}
                </div>
              ))}
            </div>
          </div>

            {/* Writable, and each entry carries its author and time. The read-only summary above is
                the narrative the stages produced; this is where a view gets recorded. */}
            <div className="enterprise-card p-5">
              <ScreeningNotesPanel
                applicationId={application.id}
                notes={application.screeningNotes}
                readOnly={supportsOnly}
                onSaved={(allNotes) =>
                  setApplication((prev) => (prev ? { ...prev, screeningNotes: allNotes } : prev))
                }
              />
            </div>

            <div className="enterprise-card p-5">
              <InterviewSummaryPanel
                applicationId={application.id}
                candidateName={application.applicantName || 'this candidate'}
                jobTitle={application.jobTitle || ''}
                // The record is where an interview is arranged from — it is the surface that knows
                // the candidate, and the one a panel member can be sent a link to.
                onSchedule={application.canScheduleInterview ? () =>
                  router.push(
                    `/interviews/schedule?applicationId=${application.id}` +
                      `&returnTo=/applications/${application.id}`,
                  )
                : undefined}
              />
            </div>

            {maySeeOffers && (
              <div className="enterprise-card p-5">
                <OfferSummaryPanel
                  offer={offer}
                  applicationId={application.id}
                  readOnly={ended}
                  onAction={fetchApplication}
                  canCreateOffer={application.canCreateOffer}
                />
              </div>
            )}

            <div className="enterprise-card p-5">
              <ConsentRequestPanel
                applicationId={application.id}
                candidateEmail={application.applicantEmail}
                candidateName={application.applicantName}
                readOnly={ended}
              />
            </div>

            {/* Everyone else starts these from the pipeline, which this role does not have. */}
            {supportsOnly && (
              <div className="enterprise-card p-5">
                <BackgroundChecksPanel
                  applicationId={application.id}
                  candidateName={application.applicantName}
                  candidateEmail={application.applicantEmail}
                  readOnly={ended}
                />
              </div>
            )}

            <div className="enterprise-card p-5">
              <ReferenceCheckPanel applicationId={application.id} readOnly={ended} />
            </div>

            <AiCandidatePanel
              applicationId={application.id}
              candidateName={application.applicantName || 'this candidate'}
              jobTitle={application.jobTitle || ''}
            />
          </div>

          <div className="space-y-4">
            <div className="enterprise-card overflow-hidden">
              <div className="px-5 py-4 border-b border-border">
                <h2 className="text-[0.8125rem] font-extrabold tracking-tight">Assessment</h2>
              </div>
              <div className="p-5">
                <TermsGrid
                  terms={[
                    {
                      label: 'Rating',
                      // A rating out of five, shown as a rating out of five. The list used to
                      // render this as a percentage with a progress bar.
                      value:
                        typeof application.rating === 'number' && application.rating > 0
                          ? `${Math.min(5, Math.round(application.rating))} of 5`
                          : undefined,
                      absent: 'Not rated',
                    },
                    {
                      label: 'Source',
                      value: application.applicationSource,
                      absent: 'Not recorded',
                    },
                    {
                      label: 'Applied',
                      value: formatDate(application.submittedAt),
                      absent: 'Not recorded',
                    },
                    {
                      label: 'Last viewed by',
                      value: application.lastViewedAt
                        ? `${application.lastViewedByName || 'Unknown'} — ${formatDate(application.lastViewedAt)}`
                        : undefined,
                      absent: 'Not yet viewed',
                    },
                  ]}
                />
              </div>
            </div>

            <div className="enterprise-card overflow-hidden">
              <div className="px-5 py-4 border-b border-border flex items-baseline justify-between gap-3">
                <h2 className="text-[0.8125rem] font-extrabold tracking-tight">Documents</h2>
                <span className="text-xs text-muted-foreground">
                  {documents.length} attached
                </span>
              </div>
              {documents.length === 0 ? (
                <p className="px-5 py-4 text-sm text-muted-foreground">
                  No documents attached to this application.
                </p>
              ) : (
                <div className="divide-y divide-border">
                  {documents.map((doc) => (
                    <a
                      key={doc.id}
                      href={doc.url}
                      target="_blank"
                      rel="noopener noreferrer"
                      className="flex items-center justify-between px-5 py-3 hover:bg-accent/50 transition-colors"
                    >
                      <div className="flex items-center min-w-0">
                        <DocumentTextIcon className="w-5 h-5 text-muted-foreground mr-3 flex-shrink-0" />
                        <div className="min-w-0">
                          <p className="text-sm font-medium text-foreground truncate">
                            {doc.filename}
                          </p>
                          <p className="text-xs text-muted-foreground">
                            {getEnumLabel('documentType', doc.type)}
                            {doc.fileSizeFormatted ? ` · ${doc.fileSizeFormatted}` : ''}
                          </p>
                        </div>
                      </div>
                      <ArrowDownTrayIcon className="w-4 h-4 text-muted-foreground flex-shrink-0 ml-3" />
                    </a>
                  ))}
                </div>
              )}
            </div>

            <div className="enterprise-card p-5">
              <VerificationReportDownload applicationId={application.id} />
            </div>

            {/* History, deliberately secondary to the decisions on the left. */}
            <div className="enterprise-card overflow-hidden">
              <div className="px-5 py-4 border-b border-border flex items-baseline justify-between gap-3">
                <h2 className="text-[0.8125rem] font-extrabold tracking-tight">Activity</h2>
                {timeline.length > 0 && (
                  <span className="text-xs text-muted-foreground">{timeline.length} recorded</span>
                )}
              </div>
              <div className="p-5">
                {timeline.length === 0 ? (
                  // "Nothing recorded" and "we could not load it" are different facts, but the
                  // honest reading of an empty list here is that this record predates the
                  // transition log — which is common, so it says that rather than nothing.
                  <p className="text-sm text-muted-foreground">
                    No stage changes are recorded against this application.
                  </p>
                ) : (
                  <ol className="space-y-3">
                    {timeline.map((event, index) => (
                      <li key={index} className="flex gap-3">
                        <span
                          aria-hidden
                          className="mt-1.5 h-2 w-2 flex-none rounded-full bg-border"
                        />
                        <div className="min-w-0">
                          <p className="text-xs text-foreground">
                            <b className="font-extrabold">
                              {event.fromStage
                                ? `${getEnumLabel('pipelineStage', event.fromStage)} → ${getEnumLabel('pipelineStage', event.toStage ?? '')}`
                                : getEnumLabel('pipelineStage', event.toStage ?? '')}
                            </b>
                            {event.performedBy && (
                              <span className="text-muted-foreground"> by {event.performedBy}</span>
                            )}
                          </p>
                          {event.reason && (
                            <p className="mt-0.5 text-xs text-muted-foreground">{event.reason}</p>
                          )}
                          {typeof event.durationInPreviousStageHours === 'number' && event.fromStage && (
                            <p className="mt-0.5 text-xs text-muted-foreground">
                              {formatDuration(event.durationInPreviousStageHours)} in{' '}
                              {getEnumLabel('pipelineStage', event.fromStage)}
                            </p>
                          )}
                          {event.createdAt && (
                            <time className="mt-0.5 block text-[0.625rem] tabular-nums text-muted-foreground">
                              {formatDate(event.createdAt)}
                            </time>
                          )}
                        </div>
                      </li>
                    ))}
                  </ol>
                )}
              </div>
              {/* Register #53: every time staff opened this record, not just pipeline stage
                  changes — collapsed by default, same convention as the requisition detail page. */}
              {!supportsOnly && (
              <div className="border-t border-border bg-muted/40 px-5 py-2.5">
                <button
                  type="button"
                  onClick={() => setShowAudit((open) => !open)}
                  aria-expanded={showAudit}
                  className="text-[0.6875rem] font-extrabold uppercase tracking-[0.08em] text-primary transition-colors hover:text-cta-hover"
                >
                  {showAudit ? 'Hide full audit log' : 'Show full audit log'}
                </button>
              </div>
              )}
              {showAudit && (
                <div className="border-t border-border px-5 py-4">
                  <AuditLogViewer entityType="APPLICATION" entityId={applicationId} />
                </div>
              )}
            </div>
          </div>
        </div>
      </div>

      <ConfirmDialog
        open={pendingAction !== null}
        title={pendingAction ? pendingAction.label : ''}
        message={
          pendingAction
            ? `${pendingAction.label} — ${application.applicantName || 'this candidate'}'s application. ${
                // The dialog used to promise this "can be reversed by changing the status again".
                // canTransitionTo returns false for every target from REJECTED, so it cannot.
                isReversible(pendingAction.status)
                  ? 'This can be changed again afterwards.'
                  : 'This is final — the status cannot be changed again afterwards.'
              }`
            : ''
        }
        confirmLabel={working ? 'Working…' : pendingAction?.label ?? 'Confirm'}
        variant="danger"
        // Only the endings that have somewhere to store a reason ask for one — see needsReason.
        // Marking someone hired is equally final and still confirms, but prompting for a reason
        // there would just produce another sentence nobody meant.
        reasonLabel={
          pendingAction && needsReason(pendingAction.status) ? 'Reason' : undefined
        }
        reasonRequired={pendingAction ? needsReason(pendingAction.status) : false}
        reasonPlaceholder="Recorded against the application and shown in the audit trail"
        onConfirm={(reason) => pendingAction && runAction(pendingAction, reason)}
        onCancel={() => setPendingAction(null)}
      />

      <ConfirmDialog
        open={undoingDuplicate}
        title="Undo the duplicate marking"
        message={`This reopens ${application.applicantName || 'this candidacy'} and puts it back at the stage it was at before it was closed. The candidate is not emailed — they were never told it closed.`}
        confirmLabel={working ? 'Restoring…' : 'Undo duplicate'}
        variant="danger"
        reasonLabel="Reason"
        reasonRequired
        reasonPlaceholder="e.g. Marked in error — a different candidate with the same surname"
        onConfirm={(reason) => {
          setUndoingDuplicate(false);
          if (!reason) return;
          void undoDuplicate(reason);
        }}
        onCancel={() => setUndoingDuplicate(false)}
      />

      <MarkDuplicateDialog
        open={markingDuplicate}
        applicationId={application.id}
        applicantId={application.applicantId}
        candidateName={application.applicantName}
        onCancel={() => setMarkingDuplicate(false)}
        onDone={() => {
          setMarkingDuplicate(false);
          toast('Recorded as a duplicate', 'success');
          fetchApplication();
        }}
      />
    </PageWrapper>
  );
}
