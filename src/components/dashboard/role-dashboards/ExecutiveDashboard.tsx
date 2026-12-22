'use client';

import React from 'react';
import IdentityBand from '@/components/record/IdentityBand';
import DecisionBar from '@/components/record/DecisionBar';
import TimeToHireKpiDashboard from '@/components/requisitions/TimeToHireKpiDashboard';
import { useFeatureGate } from '@/contexts/FeatureGateContext';
import { CardGrid, CountCard, ListCard, PanelGrid, QuickLinks, derive, listOf, plural, shortDate, useReading } from '../desk';
import type { ListRow, RoleDashboardViewProps } from '../desk';

interface RequisitionSummary {
  total: number;
  awaitingDecision: number;
  oldestWaitingDays?: number | null;
  medianDaysToApproval?: number | null;
  countsByStatus?: Record<string, number>;
}

interface RequisitionRow {
  id: string;
  jobTitle?: string;
  department?: string;
  createdAt?: string;
}

interface HrOverview {
  headcount?: { totalEmployees?: number; newHiresThisMonth?: number; terminationsThisMonth?: number };
  turnover?: { annualTurnoverRate?: number };
  departmentDistribution?: Array<{ department: string; count: number }>;
}

/** Workforce figures. Mounted only when the organisation has the employee module they come from. */
function Workforce() {
  const overview = useReading<HrOverview>('/api/analytics/hr-overview', (b) => (b?.headcount ? b : null));
  const turnover = overview?.turnover?.annualTurnoverRate;
  return (
    <PanelGrid>
      <CountCard
        title="Headcount"
        count={overview ? overview.headcount?.totalEmployees ?? null : overview}
        label="employees"
        note={overview ? [
          `${overview.headcount?.newHiresThisMonth ?? 0} joined and ${overview.headcount?.terminationsThisMonth ?? 0} left this month`,
          typeof turnover === 'number' ? `${turnover}% annual turnover` : null,
        ].filter(Boolean).join(' · ') : null}
        href="/executive/overview"
        action="Organisation overview"
      />
      <ListCard
        title="Largest departments"
        rows={derive(overview, (o) => [...(o.departmentDistribution ?? [])]
          .sort((a, b) => b.count - a.count)
          .map((d) => ({
            id: d.department || 'none',
            primary: d.department || 'No department recorded',
            badge: `${d.count} ${plural(d.count, 'person', 'people')}`,
          })))}
        empty="No departments have been recorded."
      />
    </PanelGrid>
  );
}

/** Executives view and decide nothing, so nothing here is phrased as waiting on them. */
export default function ExecutiveDashboard({ actions, roleLabel }: RoleDashboardViewProps) {
  const { isFeatureEnabled } = useFeatureGate();
  const workforce = isFeatureEnabled('EMPLOYEE_SELF_SERVICE');
  const summary = useReading<RequisitionSummary>('/api/requisitions/summary', (b) => (typeof b?.total === 'number' ? b : null));
  const approved = useReading<ListRow[]>('/api/requisitions?status=APPROVED&size=5', (b) =>
    listOf<RequisitionRow>(b)?.map((r) => ({
      id: String(r.id),
      primary: r.jobTitle || 'Untitled requisition',
      secondary: [r.department, `raised ${shortDate(r.createdAt)}`].filter(Boolean).join(' · '),
      href: `/requisitions/${r.id}`,
    })));
  const waiting = summary?.awaitingDecision ?? 0;

  return (
    <div className="space-y-4">
      <IdentityBand
        eyebrow="Overview"
        title={roleLabel ?? 'Executive'}
        subtitle="How hiring is going across the organisation"
        actions={actions}
      />
      {summary === null && (
        <DecisionBar ask="Requisition figures are unavailable at the moment." tone="stopped" />
      )}
      {summary && (
        <DecisionBar
          ask={waiting > 0
            ? `${waiting} ${plural(waiting, 'requisition is', 'requisitions are')} waiting for HR approval.`
            : 'No requisition is waiting for approval.'}
          why={waiting > 0 && typeof summary.oldestWaitingDays === 'number'
            ? `The oldest has waited ${summary.oldestWaitingDays} ${plural(summary.oldestWaitingDays, 'day')}. You can view it; HR decides.`
            : 'You have view access. HR makes the decisions.'}
          tone="settled"
        />
      )}
      <CardGrid>
        <CountCard title="Requisitions" count={derive(summary, (s) => s.total)} label="in total" href="/requisitions" action="View requisitions" />
        <CountCard
          title="Awaiting approval" count={derive(summary, (s) => s.awaitingDecision)} label="with HR"
          note={typeof summary?.medianDaysToApproval === 'number'
            ? `Approval usually takes ${summary.medianDaysToApproval} ${plural(summary.medianDaysToApproval, 'day')}` : null}
        />
        <CountCard title="Approved" count={derive(summary, (s) => s.countsByStatus?.APPROVED ?? 0)} label="open to be filled" />
      </CardGrid>
      <section aria-label="Time to hire">
        <h2 className="text-[0.8125rem] font-extrabold text-foreground">Time to hire</h2>
        <TimeToHireKpiDashboard />
      </section>
      {workforce && <Workforce />}
      <PanelGrid>
        <ListCard
          title="Approved requisitions" rows={approved} empty="No requisition is approved and open."
          href="/requisitions" action="View requisitions"
        />
        <QuickLinks
          title="Reports"
          links={[
            { label: 'Executive reports', href: '/executive/reports' },
            { label: 'Reports', href: '/reports' },
            { label: 'Analytics', href: '/analytics' },
            ...(workforce ? [
              { label: 'Budget', href: '/executive/budget' },
              { label: 'Leadership', href: '/executive/leadership' },
              { label: 'Workforce planning', href: '/executive/planning' },
            ] : []),
          ]}
        />
      </PanelGrid>
    </div>
  );
}
