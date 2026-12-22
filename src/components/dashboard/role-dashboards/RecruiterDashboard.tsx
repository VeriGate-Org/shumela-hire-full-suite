'use client';

import React, { useState, useEffect } from 'react';
import { apiFetch } from '@/lib/api-fetch';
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
import { DutyDecisionBar, ListCard, PanelGrid, candidateNameOf } from '../desk';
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
  const [overview, setOverview] = useState<RecruiterOverview | null>(null);
  const [recent, setRecent] = useState<RecentApplication[] | null | undefined>(undefined);
  const { raised } = useApprovals();
  const [loading, setLoading] = useState(true);

  useEffect(() => {
    let cancelled = false;

    (async () => {
      // The whole-set figures. Guarded rather than trusted: an error body is an object too, and
      // reading .applications off it would render a desk that looks real and empty.
      try {
        const response = await apiFetch('/api/analytics/recruiter-overview');
        const payload = response.ok ? await response.json() : null;
        if (!cancelled) setOverview(isRecruiterOverview(payload) ? payload : null);
      } catch {
        if (!cancelled) setOverview(null);
      }

      try {
        const response = await apiFetch(
          '/api/applications/manage/search?size=5&sortBy=submittedAt&sortDirection=desc',
        );
        const payload = response.ok ? await response.json() : null;
        const rows = Array.isArray(payload?.content) ? payload.content : null;
        if (!cancelled) setRecent(rows);
      } catch {
        if (!cancelled) setRecent(null);
      }

      if (!cancelled) setLoading(false);
    })();

    return () => {
      cancelled = true;
    };
  }, []);

  const acceptance = acceptanceTile(overview);
  // One source answers all four, so it is named once when it fails.
  const duty = (
    key: 'advertsPastDeadline' | 'offersLapsed' | 'offersExpiringSoon' | 'interviewsAwaitingFeedback' | 'unscreened',
    one: string, many: string, action: string, href: string,
  ): Duty => ({
    count: overview ? overview[key] : loading ? undefined : null,
    source: 'your recruitment figures', one, many, action, href,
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
                  label: 'Unscreened',
                  value: overview.unscreened,
                  tone: (overview.unscreened > 0 ? 'warning' : undefined) as 'warning' | undefined,
                },
                {
                  label: 'Interviews unwritten',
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

      <DutyDecisionBar
        duties={[
          duty('advertsPastDeadline', 'advert is past its closing date', 'adverts are past their closing date', 'Open job postings', '/job-postings'),
          duty('offersLapsed', 'offer expired without an answer', 'offers expired without an answer', 'Open offers', '/offers'),
          duty('offersExpiringSoon', 'offer expires soon', 'offers expire soon', 'Open offers', '/offers'),
          duty('interviewsAwaitingFeedback', 'interview has no feedback', 'interviews have no feedback', 'Open interviews', '/interviews'),
          duty('unscreened', 'application has not been screened', 'applications have not been screened', 'Open pipeline', '/pipeline'),
        ]}
        settled="No unscreened applications, no interviews without feedback, and no offers expiring."
      />

      {stages.length > 0 && (
        <DistributionStrip
          buckets={stages.map((stage) => ({
            label: STAGE_LABELS[stage.stage] ?? stage.stage,
            count: stage.reached,
          }))}
          footnote="Candidates who reached each stage, across every open advert."
        />
      )}

      <PanelGrid>
        <ListCard
          title="Raised by you"
          note="Waiting on others"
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
          empty="No applications have been submitted yet."
          href="/applications"
          action="Open applications"
        />
      </PanelGrid>
    </div>
  );
}
