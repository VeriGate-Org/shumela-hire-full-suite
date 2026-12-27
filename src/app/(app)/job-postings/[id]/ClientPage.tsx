'use client';

import { isHrAdministrator } from '@/config/permissions';
import React, { useCallback, useEffect, useMemo, useState } from 'react';
import { usePathname } from 'next/navigation';
import PageWrapper from '@/components/PageWrapper';
import ConfirmDialog from '@/components/ConfirmDialog';
import IdentityBand from '@/components/record/IdentityBand';
import DecisionBar, {
  PrimaryAction,
  SecondaryAction,
  DestructiveAction,
} from '@/components/record/DecisionBar';
import StageRail from '@/components/record/StageRail';
import TermsGrid from '@/components/record/TermsGrid';
import { apiFetch, refusalMessage } from '@/lib/api-fetch';
import { serverDate, serverTimeMs } from '@/lib/serverTime';
import {
  JobPostingRecord,
  approvalEffect,
  auditNote,
  buildStages,
  checkTypes,
  dwell,
  humanise,
  isJobPostingRecord,
  railFootnote,
  shortDate,
} from '@/components/job-postings/workflow';
import { viewsCaveat } from '@/components/job-postings/views';
import { screeningService } from '@/services/screeningService';
import RequestAgencySourcingModal from '@/components/job-postings/RequestAgencySourcingModal';
import { useAuth } from '@/contexts/AuthContext';

/**
 * The approval and publishing record of one job advert.
 *
 * <p>This route did not exist. A posting could be created, submitted, approved, rejected, published,
 * unpublished and closed — seven transitions, every one of them writing an audit entry — and there
 * was nowhere to see any of it. The list screen showed a status pill and that was the whole story.
 *
 * <p><b>Authority is the server's answer, not this page's.</b> Job postings are the one mechanism in
 * this product that computes {@code canBeApproved} and its siblings server-side and returns them per
 * record. Every button below is gated on those flags. Deciding here which actions to offer would
 * reintroduce exactly the client-side/server-side divergence the approval work removed.
 */

/**
 * The request parameter each workflow endpoint expects to name the acting user. Approve and reject
 * take none: the server records whoever is signed in.
 */
const ACTOR_PARAM: Record<string, string> = {
  'submit-for-approval': 'submittedBy',
  publish: 'publishedBy',
  unpublish: 'unpublishedBy',
  close: 'closedBy',
};

/** One entry in the record's audit trail. */
interface AuditEntry {
  id: string;
  timestamp?: string;
  action?: string;
  userName?: string;
  userId?: string;
  details?: string;
}

/** Register #43: one "ask this agency to source" request against this posting. */
interface SourcingRequest {
  id: string;
  agency?: { id: string; agencyName?: string };
  requestedBy?: string;
  requestedAt?: string;
  message?: string;
  status?: string;
}

/** JOB_POSTING_SUBMITTED_FOR_APPROVAL → "Submitted for approval". */
function actionLabel(action?: string): string {
  if (!action) return 'Recorded';
  return humanise(action.replace(/^JOB_POSTING_/, ''));
}

function longStamp(iso?: string): string {
  // API times carry no zone and are UTC; read as local they were two hours behind.
  const date = serverDate(iso);
  if (!date) return 'Time not recorded';
  return `${date.toLocaleDateString('en-ZA', {
    day: 'numeric',
    month: 'short',
    year: 'numeric',
  })}, ${date.toLocaleTimeString('en-ZA', { hour: '2-digit', minute: '2-digit' })}`;
}

export default function JobPostingWorkflowPage() {
  // Static export: this page is pre-rendered once with a placeholder id ("_" — see
  // generateStaticParams in page.tsx and the "/job-postings/*" rewrite in
  // ShumelaHireFrontendStack.cs). useParams() would read that build-time placeholder rather than
  // the real id on a hard load or refresh, so the id comes from the browser URL.
  const pathname = usePathname();
  const postingId = useMemo(() => {
    const parts = pathname.split('/').filter(Boolean);
    // ['job-postings', '<id>']
    return parts.length >= 2 ? parts[1] : '';
  }, [pathname]);

  const [posting, setPosting] = useState<JobPostingRecord | null>(null);
  const [trail, setTrail] = useState<AuditEntry[]>([]);
  const [trailReadable, setTrailReadable] = useState(true);
  const [loading, setLoading] = useState(true);
  const [notFound, setNotFound] = useState(false);
  const [acting, setActing] = useState(false);
  const [problem, setProblem] = useState<string | null>(null);
  // Register #126: window.prompt replaced by the shared dialog — see the foot of this component.
  const [confirmingReject, setConfirmingReject] = useState(false);
  const [notice, setNotice] = useState<string | null>(null);
  const [exporting, setExporting] = useState(false);
  const [sourcingRequests, setSourcingRequests] = useState<SourcingRequest[]>([]);
  const [sourcingModalOpen, setSourcingModalOpen] = useState(false);
  const { user } = useAuth();
  const signedIn = Boolean(user);
  const preparesOnly = isHrAdministrator(user?.role);

  const loadSourcingRequests = useCallback(async () => {
    if (!signedIn || preparesOnly || !postingId || postingId === '_') return;
    try {
      const response = await apiFetch(`/api/agencies/job-postings/${postingId}/sourcing-requests`);
      const payload = response.ok ? await response.json() : [];
      setSourcingRequests(Array.isArray(payload) ? payload : []);
    } catch {
      setSourcingRequests([]);
    }
  }, [postingId, signedIn, preparesOnly]);

  const load = useCallback(async () => {
    if (!signedIn || !postingId || postingId === '_') return;
    setLoading(true);

    try {
      const response = await apiFetch(`/api/job-postings/${postingId}`);
      const payload = response.ok ? await response.json() : null;
      if (isJobPostingRecord(payload)) {
        setPosting(payload);
        setNotFound(false);
      } else {
        setPosting(null);
        setNotFound(true);
      }
    } catch {
      setPosting(null);
      setNotFound(true);
    }

    if (preparesOnly) {
      setLoading(false);
      return;
    }

    // The trail is a second call and a lesser one: a posting that loads without it is still a
    // usable page, so a failure here narrows the page rather than breaking it. It is also
    // permission-gated more tightly than the posting itself, which is why "could not be read" is
    // shown rather than an empty history — an empty trail would be a lie, since every transition
    // writes one.
    try {
      const response = await apiFetch(`/api/audit/entity/JOB_POSTING/${postingId}`);
      if (response.ok) {
        const payload = await response.json();
        setTrail(Array.isArray(payload) ? payload : []);
        setTrailReadable(true);
      } else {
        setTrail([]);
        setTrailReadable(false);
      }
    } catch {
      setTrail([]);
      setTrailReadable(false);
    }

    setLoading(false);
  }, [postingId, signedIn, preparesOnly]);

  useEffect(() => {
    void load();
  }, [load]);

  useEffect(() => {
    void loadSourcingRequests();
  }, [loadSourcingRequests]);

  const act = useCallback(
    async (path: string, fields?: Record<string, string>) => {
      setActing(true);
      setProblem(null);
      setNotice(null);
      try {
        // The workflow endpoints read @RequestParam values, not a JSON body. Send them
        // form-encoded, as the list page's bulk actions do.
        const payload = new URLSearchParams(fields);
        const actorParam = ACTOR_PARAM[path];
        if (actorParam && user?.id != null) payload.set(actorParam, String(user.id));
        const response = await apiFetch(`/api/job-postings/${postingId}/${path}`, {
          method: 'POST',
          headers: { 'Content-Type': 'application/x-www-form-urlencoded' },
          body: payload.toString(),
        });
        if (!response.ok) {
          setProblem(await refusalMessage(response));
          // An approval can stand even though publishing after it failed, so show where it got to.
          if (path === 'approve') await load();
        } else {
          const updated: Partial<JobPostingRecord> | null = await response.json().catch(() => null);
          if (updated?.failedChannels?.length) {
            setNotice(`Not posted to ${updated.failedChannels.join(', ')}. It is live on the other channels.`);
          }
          await load();
        }
      } catch {
        setProblem('The change could not be saved. Nothing was altered.');
      } finally {
        setActing(false);
      }
    },
    [postingId, load, user?.id],
  );

  /** Register #44: every candidate's screening answers for this posting, as a CSV. */
  const handleExportAnswers = useCallback(async () => {
    if (!postingId) return;
    setExporting(true);
    setProblem(null);
    try {
      await screeningService.downloadAnswersCsv(postingId);
    } catch {
      setProblem('The screening-answers export could not be downloaded.');
    } finally {
      setExporting(false);
    }
  }, [postingId]);

  const stages = useMemo(() => (posting ? buildStages(posting) : []), [posting]);
  const checks = useMemo(() => (posting ? checkTypes(posting) : []), [posting]);

  const sortedTrail = useMemo(
    () =>
      [...trail].sort((a, b) => {
        const left = serverTimeMs(a.timestamp) ?? 0;
        const right = serverTimeMs(b.timestamp) ?? 0;
        return right - left;
      }),
    [trail],
  );

  if (loading) {
    return (
      <PageWrapper>
        <IdentityBand eyebrow="Approval & publishing record" parent={{ label: 'Job postings', href: '/job-postings' }} title="Loading…" />
      </PageWrapper>
    );
  }

  if (notFound || !posting) {
    return (
      <PageWrapper>
        <div className="space-y-4">
          <IdentityBand
            eyebrow="Approval & publishing record"
          parent={{ label: 'Job postings', href: '/job-postings' }}
            title="This posting could not be found"
            subtitle="It may have been deleted, or the link may be wrong."
          />
          <DecisionBar
            ask="Nothing to show for this reference."
            why="No job posting was returned for this id."
            tone="stopped"
          >
            <PrimaryAction onClick={() => (window.location.href = '/job-postings')}>
              Back to postings
            </PrimaryAction>
          </DecisionBar>
        </div>
      </PageWrapper>
    );
  }

  const status = posting.status;
  const liveDays = dwell(posting.publishedAt);

  return (
    <PageWrapper>
      <div className="space-y-4">
        <IdentityBand
          eyebrow="Approval & publishing record"
          parent={{ label: 'Job postings', href: '/job-postings' }}
          title={posting.title || 'Untitled posting'}
          subtitle={
            [
              posting.department,
              // Ids are opaque to a reader: say what the link means, and name the raiser only
              // when it is the reader (there is no lookup from a user id to a name here).
              posting.requisitionId ? 'From an approved requisition' : null,
              posting.createdBy && user?.id && String(posting.createdBy) === String(user.id) ? 'raised by you' : null,
            ]
              .filter(Boolean)
              .join(' · ') || 'No department or requisition recorded'
          }
          figures={[
            { label: 'Status', value: posting.statusDisplayName || humanise(status ?? 'UNKNOWN') },
            {
              label: 'In workflow',
              value:
                dwell(posting.createdAt) !== null ? `${dwell(posting.createdAt)} days` : 'Not recorded',
            },
            ...(status === 'PUBLISHED' && liveDays !== null
              ? [{ label: 'Live for', value: `${liveDays} days` }]
              : []),
          ]}
        />

        {problem && (
          <DecisionBar ask="That change was refused." why={problem} tone="stopped">
            <SecondaryAction onClick={() => setProblem(null)}>Dismiss</SecondaryAction>
          </DecisionBar>
        )}

        {notice && (
          <DecisionBar ask="Published, but not everywhere." why={notice} tone="owed">
            <SecondaryAction onClick={() => setNotice(null)}>Dismiss</SecondaryAction>
          </DecisionBar>
        )}

        {/*
          Every action is gated on the server's own flag. A posting the caller may not approve
          simply has no Approve button, rather than one that fails when pressed.
        */}
        {posting.canBeApproved && (
          <DecisionBar
            ask="This posting is waiting on your approval."
            why={`${
              posting.submittedForApprovalAt
                ? `Submitted on ${shortDate(posting.submittedForApprovalAt)}, ${dwell(
                    posting.submittedForApprovalAt,
                  )} days in this step.`
                : 'Submitted for approval.'
            } ${approvalEffect(posting.requestedChannels)}`}
            tone="owed"
          >
            <PrimaryAction disabled={acting} onClick={() => void act('approve')}>
              Approve
            </PrimaryAction>
            {posting.canBeRejected && (
              <DestructiveAction
                disabled={acting}
                onClick={() => setConfirmingReject(true)}
              >
                Reject
              </DestructiveAction>
            )}
          </DecisionBar>
        )}

        {status === 'PENDING_APPROVAL' && !posting.canBeApproved && (
          <DecisionBar
            ask="Waiting for approval — not advertised yet."
            why={`${
              user?.id && [posting.createdBy, posting.submittedBy].some((id) => id && String(id) === String(user.id))
                ? 'You raised this, so another HR Manager or Administrator decides.'
                : 'An HR Manager or Administrator decides.'
            }${
              posting.requestedChannels?.length
                ? ` Once approved it is published to ${posting.requestedChannels.join(', ')}.`
                : ''
            }`}
            tone="settled"
          />
        )}

        {posting.canBePublished && (
          <DecisionBar
            ask="Approved and ready to publish."
            why="Publishing puts this advert on the careers site and starts accepting applications."
            tone="owed"
          >
            {!preparesOnly && (
              <PrimaryAction disabled={acting} onClick={() => void act('publish')}>
                Publish
              </PrimaryAction>
            )}
          </DecisionBar>
        )}

        {status === 'PUBLISHED' && (
          <DecisionBar
            ask="Live and accepting applications."
            why={
              posting.publishedAt
                ? `Published on ${shortDate(posting.publishedAt)}${
                    // A user id, with no lookup to a name here; the audit trail below has the name.
                    posting.publishedBy && user?.id && String(posting.publishedBy) === String(user.id)
                      ? ' by you'
                      : ''
                  }.`
                : 'Published.'
            }
            tone="settled"
          >
            {!preparesOnly && posting.canBeUnpublished && (
              <SecondaryAction disabled={acting} onClick={() => void act('unpublish')}>
                Unpublish
              </SecondaryAction>
            )}
            {!preparesOnly && posting.canBeClosed && (
              <SecondaryAction disabled={acting} onClick={() => void act('close')}>
                Close posting
              </SecondaryAction>
            )}
          </DecisionBar>
        )}

        {status === 'UNPUBLISHED' && (
          <DecisionBar
            ask="Withdrawn from the careers site."
            why={`Taken down${
              posting.unpublishedAt ? ` on ${shortDate(posting.unpublishedAt)}` : ''
            }. It is not closed — it can be published again.`}
            tone="stopped"
          >
            {!preparesOnly && posting.canBePublished && (
              <PrimaryAction disabled={acting} onClick={() => void act('publish')}>
                Publish again
              </PrimaryAction>
            )}
          </DecisionBar>
        )}

        {status === 'REJECTED' && (
          <DecisionBar
            ask="Rejected at approval — not advertised."
            why="It can be amended and resubmitted, which starts the approval clock again."
            tone="stopped"
          />
        )}

        <StageRail stages={stages} footnote={railFootnote(posting)} />

        {status === 'REJECTED' && posting.rejectionReason && (
          <section aria-label="Rejection reason" className="enterprise-card border-l-4 border-l-error">
            <div className="px-5 py-4">
              <h2 className="text-[0.8125rem] font-extrabold tracking-[-0.01em] text-foreground">
                Why it was rejected
              </h2>
              <p className="mt-1.5 text-sm text-foreground">{posting.rejectionReason}</p>
            </div>
          </section>
        )}

        {posting.approvalNotes && (
          <section aria-label="Approval notes" className="enterprise-card">
            <div className="px-5 py-4">
              <h2 className="text-[0.8125rem] font-extrabold tracking-[-0.01em] text-foreground">
                Approval notes
              </h2>
              <p className="mt-1.5 text-sm text-foreground">{auditNote(posting.approvalNotes) ?? posting.approvalNotes}</p>
            </div>
          </section>
        )}

        <section aria-label="Screening answers" className="enterprise-card">
          <div className="flex items-center justify-between gap-3 px-5 py-4 flex-wrap">
            <div>
              <h2 className="text-[0.8125rem] font-extrabold tracking-[-0.01em] text-foreground">
                Screening answers
              </h2>
              <p className="mt-0.5 text-xs text-muted-foreground">
                Every candidate&apos;s screening-question answers for this posting, as a CSV — filter
                it in a spreadsheet against whichever criteria are mandatory.
              </p>
            </div>
            <SecondaryAction disabled={exporting} onClick={() => void handleExportAnswers()}>
              {exporting ? 'Exporting…' : 'Export Answers (CSV)'}
            </SecondaryAction>
          </div>
        </section>

        {!preparesOnly && <section aria-label="Agency sourcing" className="enterprise-card">
          <div className="flex items-center justify-between gap-3 px-5 py-4 flex-wrap">
            <div>
              <h2 className="text-[0.8125rem] font-extrabold tracking-[-0.01em] text-foreground">
                Agency sourcing
              </h2>
              <p className="mt-0.5 text-xs text-muted-foreground">
                Ask an approved agency from the panel to source for this role. Candidates they send
                back are still logged the usual way, from the agencies screen.
              </p>
            </div>
            <SecondaryAction onClick={() => setSourcingModalOpen(true)}>
              Request agency sourcing
            </SecondaryAction>
          </div>
          {sourcingRequests.length > 0 && (
            <div className="border-t border-border px-5 py-3 space-y-2">
              {sourcingRequests.map((request) => (
                <div key={request.id} className="flex items-center justify-between gap-3 text-sm">
                  <span className="text-foreground">
                    {request.agency?.agencyName || 'Unknown agency'}
                    {request.requestedAt && (
                      <span className="text-xs text-muted-foreground">
                        {' '}
                        · asked {shortDate(request.requestedAt)}
                      </span>
                    )}
                  </span>
                  <span className="text-xs text-muted-foreground">{humanise(request.status ?? '')}</span>
                </div>
              ))}
            </div>
          )}
        </section>}

        <RequestAgencySourcingModal
          open={sourcingModalOpen}
          onClose={() => setSourcingModalOpen(false)}
          jobPostingId={postingId}
          requestedBy={user?.name || user?.email}
          onRequested={() => void loadSourcingRequests()}
        />

        <section aria-label="What is being advertised" className="enterprise-card">
          <div className="flex items-baseline justify-between gap-3 px-5 py-4 border-b border-border flex-wrap">
            <h2 className="text-[0.8125rem] font-extrabold tracking-[-0.01em] text-foreground">
              What is being advertised
            </h2>
            <span className="text-xs text-muted-foreground">
              {status === 'PENDING_APPROVAL' ? 'Locked while awaiting approval' : 'As recorded'}
            </span>
          </div>
          <TermsGrid
            terms={[
              {
                label: 'Employment type',
                value: posting.employmentTypeDisplayName,
                absent: 'Not recorded',
              },
              {
                label: 'Experience level',
                value: posting.experienceLevelDisplayName,
                absent: 'Not recorded',
              },
              { label: 'Location', value: posting.location, absent: 'Not recorded' },
              {
                label: 'Salary range',
                // Omitted rather than shown as a range of zero: a role advertised at nothing is a
                // different statement from one advertised without a range.
                value: posting.salaryRange || undefined,
                absent: 'No range captured',
              },
              {
                label: 'Positions',
                value: posting.positionsAvailable,
                absent: 'Not recorded',
              },
              {
                label: 'Applications close',
                value: shortDate(posting.applicationDeadline),
                absent: 'No closing date set',
              },
            ]}
          />
        </section>

        {checks.length > 0 && (
          <section aria-label="Verification required" className="enterprise-card">
            <div className="flex items-baseline justify-between gap-3 px-5 py-4 border-b border-border flex-wrap">
              <h2 className="text-[0.8125rem] font-extrabold tracking-[-0.01em] text-foreground">
                Verification required before hire
              </h2>
              <span className="text-xs text-muted-foreground">Inherited from the requisition</span>
            </div>
            <div className="px-5 py-4">
              <ul className="m-0 flex list-none flex-col gap-2.5 p-0">
                {checks.map((check) => (
                  <li key={check} className="flex items-center gap-2.5 text-[0.8125rem] font-semibold text-foreground">
                    <span
                      aria-hidden="true"
                      className="grid h-[17px] w-[17px] flex-none place-items-center rounded-[5px] bg-surface-teal text-[0.625rem] font-extrabold text-accent-teal"
                    >
                      &#10003;
                    </span>
                    {humanise(check)}
                  </li>
                ))}
              </ul>
              {posting.enforceCheckCompletion && (
                <p className="mt-3 text-xs text-muted-foreground">
                  Progression is blocked past Background Check until every one of these is completed
                  and clear. Approving this posting commits the panel to that gate.
                </p>
              )}
            </div>
          </section>
        )}

        {/*
          Reach, shown as two counts and nothing more.

          JobPostingService increments viewsCount on every getJobPostingBySlug with no session or IP
          dedup, and carries a TODO saying so — one candidate refreshing five times is five views.
          That rules out the conversion rate and the per-day average the design drew, both of which
          would read as precise while resting on an inflated denominator. Both counters are also
          scalars: no time series exists for either, so there is no sparkline to draw.
        */}
        {(status === 'PUBLISHED' || status === 'UNPUBLISHED' || status === 'CLOSED') && (
          <section aria-label="Reach" className="enterprise-card">
            <div className="flex items-baseline justify-between gap-3 px-5 py-4 border-b border-border flex-wrap">
              <h2 className="text-[0.8125rem] font-extrabold tracking-[-0.01em] text-foreground">
                Interest
              </h2>
              <span className="text-xs text-muted-foreground">Since publishing</span>
            </div>
            <TermsGrid
              terms={[
                {
                  label: 'Page views',
                  value: posting.viewsCount,
                  absent: 'Not counted',
                },
                {
                  label: 'Applications',
                  value: posting.applicationsCount,
                  absent: 'Not counted',
                },
              ]}
            />
            {/*
              What the figure means depends on when this posting went live. Deduplicated counting
              began on the date in views.ts; a total accumulated before then includes repeats and
              staff previews and cannot be corrected, because no per-view record was ever kept.
            */}
            {viewsCaveat(posting.publishedAt, posting.viewsCount) && (
              <p className="px-5 pb-4 text-xs text-muted-foreground">
                {viewsCaveat(posting.publishedAt, posting.viewsCount)}
              </p>
            )}
          </section>
        )}

        {!preparesOnly && <section aria-label="Audit trail" className="enterprise-card">
          <div className="flex items-baseline justify-between gap-3 px-5 py-4 border-b border-border flex-wrap">
            <h2 className="text-[0.8125rem] font-extrabold tracking-[-0.01em] text-foreground">
              Audit trail
            </h2>
            <span className="text-xs text-muted-foreground">
              {trailReadable
                ? `${sortedTrail.length} ${sortedTrail.length === 1 ? 'entry' : 'entries'}`
                : 'Not readable'}
            </span>
          </div>
          <div className="px-5 pb-4 pt-1.5">
            {!trailReadable ? (
              <p className="py-3 text-sm text-muted-foreground">
                The audit trail could not be read with your permissions. Every change to this
                posting is recorded — this is not an empty history.
              </p>
            ) : sortedTrail.length === 0 ? (
              <p className="py-3 text-sm text-muted-foreground">No entries recorded.</p>
            ) : (
              <ol className="m-0 list-none p-0">
                {sortedTrail.map((entry, index) => {
                  const note = auditNote(entry.details);
                  return (
                    <li key={entry.id} className="relative py-2.5 pl-[26px]">
                      {index < sortedTrail.length - 1 && (
                        <span aria-hidden="true" className="absolute left-[5px] top-[19px] -bottom-2.5 w-0.5 bg-border" />
                      )}
                      <span
                        aria-hidden="true"
                        className={`absolute left-0 top-[15px] h-3 w-3 rounded-full border-2 ${
                          index === 0 && status === 'PUBLISHED'
                            ? 'border-cta bg-cta'
                            : 'border-accent-teal bg-accent-teal'
                        }`}
                      />
                      <p className="m-0 text-[0.8125rem] font-extrabold tracking-tight text-foreground">
                        {actionLabel(entry.action)}
                      </p>
                      <p className="m-0 mt-px text-[0.6875rem] text-muted-foreground">
                        {[entry.userName, longStamp(entry.timestamp)].filter(Boolean).join(' · ')}
                      </p>
                      {note && (
                        <p className="mt-1.5 mb-0 rounded-control border border-border bg-muted px-2.5 py-2 text-xs leading-relaxed text-foreground">
                          {note}
                        </p>
                      )}
                    </li>
                  );
                })}
              </ol>
            )}
          </div>
        </section>}
      </div>

      {/*
        Register #126: this was a `window.prompt`. It is not styleable, not translatable, cannot be
        dismissed with the page's own affordances, and is suppressed outright by some browsers — a
        rejection that silently does nothing. It also sat alone among this register's destructive
        actions in having no confirmation step: the prompt *was* the confirmation.
      */}
      <ConfirmDialog
        open={confirmingReject}
        title="Reject this posting"
        message="The posting goes back to its creator as rejected and they are notified. Your reason is shown on the record and in the audit trail."
        confirmLabel={acting ? 'Rejecting…' : 'Reject posting'}
        variant="danger"
        reasonLabel="Reason for rejection"
        reasonRequired
        reasonPlaceholder="e.g. Grade and salary band do not match the approved structure"
        onConfirm={(reason) => {
          // reasonRequired already holds the button disabled while blank; this narrows the type
          // without inventing a fallback value, which is the whole point of the register.
          if (!reason) return;
          setConfirmingReject(false);
          void act('reject', { rejectionReason: reason });
        }}
        onCancel={() => setConfirmingReject(false)}
      />
    </PageWrapper>
  );
}
