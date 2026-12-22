'use client';

import React from 'react';
import IdentityBand from '@/components/record/IdentityBand';
import { ADMIN_AREAS, overdueRequests } from '@/components/admin/console';
import type { DsarLike } from '@/components/admin/console';
import { useAuth } from '@/contexts/AuthContext';
import { useFeatureGate } from '@/contexts/FeatureGateContext';
import {
  CardGrid, CountCard, DutyDecisionBar, ListCard, PanelGrid, QuickLinks,
  derive, listOf, totalOf, useReading,
} from '../desk';
import type { RoleDashboardViewProps } from '../desk';
import { useApprovals } from '../useApprovals';
import RecentActivityCard from '../RecentActivityCard';

/**
 * People, permissions, compliance and the audit trail.
 *
 * <p>The processor, memory and uptime figures that used to be here were random numbers. Nothing in
 * the product measures them, so they are gone rather than restyled.
 */
export default function AdminDashboard({ actions, roleLabel }: RoleDashboardViewProps) {
  const { hasPermission } = useAuth();
  const { isFeatureEnabled } = useFeatureGate();
  const popia = isFeatureEnabled('POPIA_COMPLIANCE');
  const { waiting, waitingCount } = useApprovals();
  const users = useReading('/api/admin/users?page=0&size=1', totalOf);
  const requests = useReading(popia ? '/api/compliance/popia/dsar?page=0&size=200' : null, (body) => listOf<DsarLike>(body));
  const overdue = derive(requests, (rows) => overdueRequests(rows).length);

  return (
    <div className="space-y-4">
      <IdentityBand
        eyebrow="Your desk"
        title={roleLabel ?? 'Administrator'}
        subtitle="People, permissions, compliance and the audit trail"
        actions={actions}
      />
      <DutyDecisionBar
        duties={[
          ...(popia ? [{
            count: overdue, source: 'data requests', action: 'Open compliance', href: '/admin/compliance',
            one: 'personal data request is past its 30-day deadline',
            many: 'personal data requests are past their 30-day deadline',
          }] : []),
          {
            count: waitingCount, source: 'approvals', action: 'Open approvals', href: '/approvals',
            one: 'approval is waiting', many: 'approvals are waiting',
          },
        ]}
        settled={popia ? 'No approvals are waiting and no personal data request is overdue.' : 'No approvals are waiting.'}
      />
      <CardGrid>
        <CountCard title="Users" count={users} label="with an account" href="/admin/permissions" action="Users and permissions" />
        <CountCard title="Approvals" count={waitingCount} label="waiting" href="/approvals" action="Open approvals" />
        {popia && (
          <CountCard
            title="Personal data requests" count={overdue} label="past the deadline" tone="attention"
            href="/admin/compliance" action="Open compliance"
          />
        )}
      </CardGrid>
      <PanelGrid>
        <ListCard
          title="Approvals waiting" note="Longest wait first" rows={waiting}
          empty="No approvals are waiting." href="/approvals" action="Open approvals"
        />
        <RecentActivityCard href="/admin/audit-logs" />
      </PanelGrid>
      <QuickLinks
        title="Administration"
        links={ADMIN_AREAS.filter((area) => hasPermission(area.permission) && (!area.feature || isFeatureEnabled(area.feature)))}
      />
    </div>
  );
}
