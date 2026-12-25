'use client';

import React from 'react';
import OwnWorkFilter from '@/components/record/OwnWorkFilter';
import { useOwnWork, withOwnWork } from '@/hooks/useOwnWork';
import IdentityBand from '@/components/record/IdentityBand';
import DistributionStrip from '@/components/record/DistributionStrip';
import {
  RecruiterOverview,
  acceptanceTile,
  funnel,
  funnelAvailable,
  isRecruiterOverview,
  FUNNEL_STAGES,
  STAGE_LABELS,
} from '../overview';
import { CountCard, DutyDecisionBar, ListCard, PanelGrid, QuickLinks, candidateNameOf, derive, listOf, useReading } from '../desk';
import JobsPanel from '../JobsPanel';
import { RecruiterJobs, isRecruiterJobs } from '../recruiterJobs';
import type { Duty, RoleDashboardViewProps } from '../desk';
import { useApprovals } from '../useApprovals';
import { getStatusLabel } from '@/utils/enumLabels';

/**
 * What is on a recruiter's desk, on the screen they land on after signing in.
 *
 * <p><b>This dashboard used to invent its own content.</b> "Recent Sourcing Activities" was four
 * hardcoded strings — "Contacted 5 developers on LinkedIn", "Sarah Chen responded to interview
 * invitation" — rendered as if they were this tenant's activity, with timestamps. Five "Recruiting
 * Tools" buttons carried no click handler at all. None of it was marked as a placeholder anywhere
 * on screen.
 *
 * <p>It also ignored the endpoint built for exactly this purpose. {@code RecruiterDashboardResponse}
 * has existed since #278, composed from the same summaries the pipeline, offers and applications
 * screens use so the figures cannot disagree with the pages they link to — and only
 * {@code /recruiter-dashboard} consumed it. A recruiter therefore saw invented activity on their
 * landing page and real figures on a separate nav item.
 *
 * <p>Now: the band, bar and strip the rest of the product uses, over the real overview. Everything
 * on this screen is either sourced or absent with its reason given.
 *
 * <p>It opens on what this recruiter raised or is assigned to. Removing the filter shows everyone's.
 */

/** A recent application, as the management search returns it. */
interface RecentApplication {
  id: string;
  candidateName?: string;
  jobTitle?: string;
  status?: string;
  submittedAt?: string;
}

function relativeDay(iso?: string): string {
  if (!iso) return 'Date not recorded';
  const then = new Date(iso);
  if (Number.isNaN(then.getTime())) return 'Date not recorded';
  const days = Math.floor((Date.now() - then.getTime()) / 86_400_000);
  if (days <= 0) return 'Today';
  if (days === 1) return 'Yesterday';
  return `${days} days ago`;
}

export default function RecruiterDashboard({ actions, roleLabel }: RoleDashboardViewProps) {
  const own = useOwnWork();
  const mineOnly = own.mine;
  // Carried into the pages these figures link to, so they open on the same records.
  const page = (href: string) => (mineOnly ? href : `${href}${href.includes('?') ? '&' : '?'}everyone=1`);
  // Guarded rather than trusted: an error body is an object too, and reading .applications off it
  // would render a desk that looks real and empty.
  const reading = useReading<RecruiterOverview>(own.ready ? withOwnWork('/api/analytics/recruiter-overview', mineOnly) : null, (body) =>
    isRecruiterOverview(body) ? body : null);
  const overview = reading ?? null;
  const loading = reading === undefined;
  const jobs = useReading<RecruiterJobs>(own.ready ? withOwnWork('/api/analytics/recruiter-jobs', mineOnly) : null, (body) =>
    isRecruiterJobs(body) ? body : null);
  const recent = useReading<RecentApplication[]>(
    own.ready ? withOwnWork('/api/applications/manage/search?size=5&sortBy=submittedAt&sortDirection=desc', mineOnly) : null, listOf);
  const { raised } = useApprovals();

  const acceptance = acceptanceTile(overview);
  // One source answers all four, so it is named once when it fails.
  const duty = (
    key: 'advertsPastDeadline' | 'offersLapsed' | 'offersExpiringSoon' | 'interviewsAwaitingFeedback' | 'unscreened',
    one: string, many: string, action: string, href: string,
  ): Duty => ({
    count: overview ? overview[key] : loading ? undefined : null,
    source: 'the recruitment figures', one, many, action, href,
  });
  const stages = funnelAvailable(overview) ? funnel(overview, FUNNEL_STAGES) : [];

  return (
    <div className="space-y-4">
      <IdentityBand
        eyebrow="Your desk"
        title={roleLabel ?? 'Recruiter'}
        subtitle={
          overview
            ? `${overview.applications} ${overview.applications === 1 ? 'application' : 'applications'} · ${overview.openAdverts} ${overview.openAdverts === 1 ? 'advert' : 'adverts'} open`
            : loading
              ? 'Loading your desk…'
              : 'Counts unavailable'
        }
        figures={
          overview
            ? [
                {
                  label: 'Awaiting feedback',
                  value: overview.interviewsAwaitingFeedback,
                  tone: (overview.interviewsAwaitingFeedback > 0 ? 'warning' : undefined) as
                    | 'warning'
                    | undefined,
                },
                // A rate over too few settled offers is noise wearing a percentage sign, so it is left
                // out until there are enough. Recruiter Analytics states the threshold.
                ...(acceptance.kind === 'value' ? [{ label: 'Offer acceptance', value: `${acceptance.value}%` }] : []),
              ]
            : []
        }
       actions={actions}
      />

      <OwnWorkFilter own={own} shows="figures and applications" />

      <DutyDecisionBar
        duties={[
          duty('advertsPastDeadline', 'advert is past its closing date', 'adverts are past their closing date', 'Open job postings', page('/job-postings')),
          duty('offersLapsed', 'offer expired without an answer', 'offers expired without an answer', 'Open offers', page('/offers')),
          duty('offersExpiringSoon', 'offer expires soon', 'offers expire soon', 'Open offers', page('/offers')),
          duty('interviewsAwaitingFeedback', 'interview has no feedback', 'interviews have no feedback', 'Open interviews', page('/interviews')),
          duty('unscreened', 'application has not been screened', 'applications have not been screened', 'Open pipeline', page('/pipeline')),
        ]}
        settled="No unscreened applications, no interviews without feedback, and no offers expiring."
      />

      <div className="grid grid-cols-1 gap-4 sm:grid-cols-2 lg:grid-cols-5">
        <CountCard title="To screen" count={derive(reading, (o) => o.unscreened)} label="not screened"
          note={overview ? `${overview.applicationsLast7Days} received in the last 7 days` : null}
          href={page('/applications?filter=unscreened')} action="Screen applications" />
        <CountCard title="In process" count={derive(reading, (o) => o.inProcess ?? null)} label="being assessed"
          href={page('/applications?filter=in-process')} action="View candidates" />
        <CountCard title="Offers" count={derive(reading, (o) => o.atOffer ?? null)} label="at offer stage"
          href={page('/applications?filter=offer')} action="View candidates" />
        <CountCard title="Hired" count={derive(reading, (o) => o.hiredThisYear ?? null)} label="this year"
          note={typeof overview?.hired === 'number' ? `${overview.hired} in total` : null}
          href={page('/applications?filter=hired')} action="View all hired" />
        <CountCard title="Adverts closing" count={derive(reading, (o) => o.advertsClosingSoon ?? null)} label="in the next 7 days"
          note={overview ? `${overview.openAdverts} open to applicants` : null}
          href={page('/job-postings?filter=closing-soon')} action="View adverts" />
      </div>

      <JobsPanel key={String(mineOnly)} reading={jobs} mine={mineOnly} />

      {jobs && (
        <DistributionStrip
          buckets={[
            { label: 'On target', count: jobs.timeToHire.ON_TARGET ?? 0, detail: 'Open, within target' },
            { label: 'Overdue', count: jobs.timeToHire.OVERDUE ?? 0, detail: 'Open, past target', tone: 'critical' },
            { label: 'Target met', count: jobs.timeToHire.TARGET_MET ?? 0, detail: 'Filled in time', tone: 'positive' },
            { label: 'Closed late', count: jobs.timeToHire.CLOSED_LATE ?? 0, detail: 'Filled past target', tone: 'warning' },
            { label: 'No target', count: jobs.timeToHire.NO_TARGET ?? 0, detail: 'No target was set' },
          ]}
          footnote={`Time to hire, counted from approval, on ${mineOnly ? 'your requisitions' : 'every requisition'}.`}
        />
      )}

      {stages.length > 0 && (
        <DistributionStrip
          buckets={stages.map((stage) => ({
            label: STAGE_LABELS[stage.stage] ?? stage.stage,
            count: stage.reached,
          }))}
          footnote={`Candidates who reached each stage in the last 90 days, ${mineOnly ? 'on your vacancies' : 'on every vacancy'}.`}
        />
      )}

      <PanelGrid>
        <ListCard
          title="Waiting on others"
          note="Raised by you"
          rows={raised}
          empty="Nothing you raised is waiting on someone else."
          href="/approvals"
          action="Open approvals"
        />
        <ListCard
          title="Newest applications"
          rows={recent && recent.map((application) => ({
            id: String(application.id),
            primary: candidateNameOf(application) || 'Name not recorded',
            secondary: `${application.jobTitle || 'Role not recorded'} · ${relativeDay(application.submittedAt)}`,
            badge: application.status ? getStatusLabel(application.status) : undefined,
            href: `/applications/${application.id}`,
          }))}
          empty={mineOnly ? 'No applications yet on your vacancies.' : 'No applications have been submitted yet.'}
          href={page('/applications')}
          action="Open applications"
        />
      </PanelGrid>
      {/* RECRUITER holds interview_questions:manage but not view_admin_console, so the
          Administration sidebar entry and console tile (the usual way in) are both invisible to
          it — same shape as HrAdministratorDashboard's own quick link, the only way a Recruiter
          can reach the question bank they can already write to via the API. */}
      <QuickLinks links={[{ label: 'Interview question bank', href: '/settings/interview-questions' }]} />
    </div>
  );
}
