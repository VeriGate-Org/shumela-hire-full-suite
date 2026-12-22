'use client';

import React from 'react';
import IdentityBand from '@/components/record/IdentityBand';
import TimeToHireKpiDashboard from '@/components/requisitions/TimeToHireKpiDashboard';
import { useFeatureGate } from '@/contexts/FeatureGateContext';
import {
  CardGrid, CountCard, DutyDecisionBar, ListCard, PanelGrid, QuickLinks,
  derive, listOf, plural, useReading,
} from '../desk';
import type { RoleDashboardViewProps } from '../desk';
import { useApprovals } from '../useApprovals';
import RecentActivityCard from '../RecentActivityCard';

interface PostingSummary { openToApplicants: number; pastDeadline: number }
interface InterviewSummary { nextSevenDays: number; awaitingWriteUp: number }
interface OfferSummary { withCandidate: number; expiringSoon: number }

/**
 * The HR Manager is the final approver, so approvals come first. HR module links and counts appear
 * only when the organisation has that module.
 */
export default function HRDashboard({ actions, roleLabel }: RoleDashboardViewProps) {
  const { isFeatureEnabled } = useFeatureGate();
  const onboarding = isFeatureEnabled('EMPLOYEE_SELF_SERVICE');
  const { waiting, waitingCount, raised } = useApprovals();
  const postings = useReading<PostingSummary>('/api/job-postings/summary', (b) => (typeof b?.openToApplicants === 'number' ? b : null));
  const interviews = useReading<InterviewSummary>('/api/interviews/summary', (b) => (typeof b?.nextSevenDays === 'number' ? b : null));
  const offers = useReading<OfferSummary>('/api/offers/summary', (b) => (typeof b?.withCandidate === 'number' ? b : null));
  const starters = useReading(onboarding ? '/api/onboarding/new-starters' : null, (b) =>
    listOf<{ checklistId?: string | null }>(b)?.filter((s) => !s.checklistId).length);

  return (
    <div className="space-y-4">
      <IdentityBand
        eyebrow="Your desk"
        title={roleLabel ?? 'HR Manager'}
        subtitle="Final approvals, and how hiring is going"
        actions={actions}
      />
      <DutyDecisionBar
        duties={[
          {
            count: waitingCount, source: 'approvals', action: 'Open approvals', href: '/approvals',
            one: 'approval is waiting', many: 'approvals are waiting',
          },
          {
            count: derive(offers, (o) => o.expiringSoon), source: 'offers', action: 'Open offers', href: '/offers',
            one: 'offer expires soon', many: 'offers expire soon',
          },
          {
            count: derive(postings, (p) => p.pastDeadline), source: 'job postings', action: 'Open job postings', href: '/job-postings',
            one: 'job posting is past its closing date', many: 'job postings are past their closing date',
          },
        ]}
        settled="No approvals are waiting, no offers are about to expire and no posting is past its closing date."
      />
      <PanelGrid>
        <ListCard
          title="Approvals waiting" note="Longest wait first" rows={waiting}
          empty="No approvals are waiting." href="/approvals" action="Open approvals"
        />
        <ListCard
          title="Raised by you" note="Waiting on others" rows={raised}
          empty="Nothing you raised is waiting on someone else." href="/approvals" action="Open approvals"
        />
      </PanelGrid>
      <CardGrid>
        <CountCard
          title="Job postings" count={derive(postings, (p) => p.openToApplicants)} label="open to applicants"
          note={postings ? `${postings.pastDeadline} past the closing date` : null}
          href="/job-postings" action="Open job postings"
        />
        <CountCard
          title="Interviews" count={derive(interviews, (i) => i.nextSevenDays)} label="in the next 7 days"
          note={interviews ? `${interviews.awaitingWriteUp} finished without feedback` : null}
          href="/interviews" action="Open schedule"
        />
        <CountCard
          title="Offers" count={derive(offers, (o) => o.withCandidate)} label="with candidates"
          note={offers ? `${offers.expiringSoon} ${plural(offers.expiringSoon, 'expires', 'expire')} soon` : null}
          href="/offers" action="Open offers"
        />
        {onboarding && (
          <CountCard title="New starters" count={starters} label="without an onboarding checklist" href="/onboarding" action="Open onboarding" />
        )}
      </CardGrid>
      <section aria-label="Time to hire">
        <h2 className="text-[0.8125rem] font-extrabold text-foreground">Time to hire</h2>
        <TimeToHireKpiDashboard />
      </section>
      <PanelGrid>
        <RecentActivityCard />
        <QuickLinks
          links={[
            { label: 'Requisitions', href: '/requisitions' },
            { label: 'Applications', href: '/applications' },
            { label: 'Pipeline', href: '/pipeline' },
            { label: 'Analytics', href: '/analytics' },
            ...(isFeatureEnabled('LEAVE_MANAGEMENT') ? [{ label: 'Leave', href: '/leave' }] : []),
            ...(onboarding ? [{ label: 'Employees', href: '/employee' }] : []),
            ...(isFeatureEnabled('TRAINING_MANAGEMENT') ? [{ label: 'Performance', href: '/performance' }] : []),
          ]}
        />
      </PanelGrid>
    </div>
  );
}
