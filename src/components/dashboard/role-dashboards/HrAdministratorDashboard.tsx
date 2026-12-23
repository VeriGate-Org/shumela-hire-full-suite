'use client';

import React from 'react';
import IdentityBand from '@/components/record/IdentityBand';
import { useAuth } from '@/contexts/AuthContext';
import { useFeatureGate } from '@/contexts/FeatureGateContext';
import { CardGrid, CountCard, DutyDecisionBar, ListCard, PanelGrid, QuickLinks, listOf, plural, totalOf, useReading } from '../desk';
import type { ListRow, RoleDashboardViewProps } from '../desk';
import { useApprovals } from '../useApprovals';

interface TeamRequisition { id: string; jobTitle?: string; department?: string; location?: string; teamMemberIds?: string[] }

/** The five things an HR Administrator coordinates, each with what is outstanding and a way in. */
export default function HrAdministratorDashboard({ actions, roleLabel }: RoleDashboardViewProps) {
  const { user } = useAuth();
  const { isFeatureEnabled } = useFeatureGate();
  const onboarding = isFeatureEnabled('EMPLOYEE_SELF_SERVICE');
  const requisitions = useReading('/api/requisitions?status=APPROVED&size=200', (b) => {
    const rows = listOf<TeamRequisition>(b);
    return rows && { total: totalOf(b) ?? rows.length, rows };
  });
  const mine: ListRow[] | null | undefined = requisitions && requisitions.rows
    .filter((r) => !!user?.id && r.teamMemberIds?.includes(user.id))
    .map((r) => ({
      id: String(r.id),
      primary: r.jobTitle || 'Untitled requisition',
      secondary: [r.department, r.location].filter(Boolean).join(' · '),
      href: `/requisitions/${r.id}`,
    }));
  const interviews = useReading<number>('/api/interviews/summary', (b) => b?.nextSevenDays);
  const references = useReading<number>('/api/reference-checks/needs-follow-up', (b) => listOf(b)?.length);
  const offers = useReading<number>('/api/offers/summary', (b) => (b?.countsByStatus ? b.countsByStatus.APPROVED ?? 0 : null));
  const starters = useReading<number>(onboarding ? '/api/onboarding/new-starters' : null, (b) =>
    listOf<{ checklistId?: string | null }>(b)?.filter((s) => !s.checklistId).length);
  const { raised } = useApprovals();

  return (
    <div className="space-y-4">
      <IdentityBand
        eyebrow="Your desk"
        title={roleLabel ?? 'HR Administrator'}
        subtitle="Postings, interviews, checks, offer packs and day one"
        actions={actions}
      />
      <DutyDecisionBar
        duties={[
          {
            count: offers, source: 'offers', action: 'Open offers', href: '/offers',
            one: 'approved offer is ready to send', many: 'approved offers are ready to send',
          },
          {
            count: references, source: 'reference checks', action: 'Open applications', href: '/applications',
            one: 'reference check needs a follow-up', many: 'reference checks need a follow-up',
          },
          ...(onboarding ? [{
            count: starters, source: 'new starters', action: 'Open onboarding', href: '/onboarding',
            one: 'new starter has no onboarding checklist', many: 'new starters have no onboarding checklist',
          }] : []),
        ]}
        settled="No offer is ready to send and no reference check needs a follow-up."
      />
      <CardGrid>
        <CountCard
          title="Job postings" count={requisitions ? requisitions.total : requisitions} label={plural(requisitions?.total ?? 0, 'approved requisition')}
          href="/requisitions" action="View requisitions"
        />
        <CountCard title="Interviews" count={interviews} label="in the next 7 days" href="/interviews" action="Open schedule" />
        <CountCard title="Reference checks" count={references} label={plural(references ?? 0, 'needs a follow-up', 'need a follow-up')} href="/applications" action="Open applications" />
        <CountCard title="Offer packs" count={offers} label="approved, ready to send" href="/offers" action="Open offers" />
        {onboarding && (
          <CountCard title="New starters" count={starters} label="without an onboarding checklist" href="/onboarding" action="Open onboarding" />
        )}
      </CardGrid>
      <PanelGrid>
        <ListCard
          title="Requisitions you are on the team for" rows={mine}
          empty="You have not been added to the team of an approved requisition."
          href="/requisitions" action="View requisitions"
        />
        <ListCard
          title="Raised by you" note="Waiting on others" rows={raised}
          empty="Nothing you raised is waiting on someone else." href="/approvals" action="Open approvals"
        />
      </PanelGrid>
      {/* This role holds interview_questions:manage but not view_admin_console, so the
          Administration sidebar entry and console tile (the usual way in) are both invisible to
          it — this is the only way an HR Administrator can reach the question bank at all. */}
      <QuickLinks links={[{ label: 'Interview question bank', href: '/settings/interview-questions' }]} />
    </div>
  );
}
