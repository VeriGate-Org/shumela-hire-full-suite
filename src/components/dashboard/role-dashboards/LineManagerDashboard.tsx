'use client';

import React from 'react';
import IdentityBand from '@/components/record/IdentityBand';
import { useAuth } from '@/contexts/AuthContext';
import { useFeatureGate } from '@/contexts/FeatureGateContext';
import { CountCard, DutyDecisionBar, ListCard, PanelGrid, QuickLinks, derive, listOf, shortDate, useReading } from '../desk';
import type { RoleDashboardViewProps } from '../desk';
import InternalJobsCard from '../InternalJobsCard';

interface Person { id: string; firstName?: string; lastName?: string; jobTitle?: string; department?: string }
interface Leave { id: string; employeeName?: string; leaveTypeName?: string; startDate?: string; endDate?: string }
interface Overtime { id: string; employee?: Person; date?: string; hours?: number }

const nameOf = (person?: Person) => [person?.firstName, person?.lastName].filter(Boolean).join(' ').trim() || 'Name not recorded';
const dates = (leave: Leave) => `${shortDate(leave.startDate)} to ${shortDate(leave.endDate)}`;

/**
 * A line manager's team, where the organisation has those modules, and the two things every line
 * manager has: internal vacancies and job profiles.
 *
 * <p>Team requests need the person's own employee record. Without one the rest of the screen still
 * works, and says what is missing.
 */
export default function LineManagerDashboard({ actions, roleLabel }: RoleDashboardViewProps) {
  const { user, hasPermission } = useAuth();
  const { isFeatureEnabled } = useFeatureGate();
  const has = {
    team: isFeatureEnabled('EMPLOYEE_SELF_SERVICE'),
    leave: isFeatureEnabled('LEAVE_MANAGEMENT'),
    time: isFeatureEnabled('TIME_ATTENDANCE'),
  };
  const anyTeamModule = has.team || has.leave || has.time;
  const id = user?.employeeId ? encodeURIComponent(user.employeeId) : null;

  const reports = useReading(id && anyTeamModule ? `/api/employees/${id}/direct-reports` : null, (b) => listOf<Person>(b));
  const leave = useReading(id && has.leave ? `/api/leave/requests/pending?managerId=${id}` : null, (b) => listOf<Leave>(b));
  // This endpoint returns the whole organisation's overtime, so only direct reports are kept.
  const allOvertime = useReading(id && has.time ? '/api/attendance/overtime/pending' : null, (b) => listOf<Overtime>(b));
  const overtime = reports === null || allOvertime === null ? null
    : reports && allOvertime ? allOvertime.filter((o) => reports.some((r) => r.id === o.employee?.id)) : undefined;
  const mayManageProfiles = hasPermission('manage_job_profiles');
  const profiles = useReading(mayManageProfiles ? '/api/job-profiles' : null, (b) => listOf(b)?.length);

  return (
    <div className="space-y-4">
      <IdentityBand
        eyebrow={anyTeamModule ? 'Your team' : 'Your desk'}
        title={roleLabel ?? 'Line Manager'}
        subtitle={anyTeamModule ? 'Requests from your team, and vacancies inside the organisation' : 'Internal vacancies and job profiles'}
        actions={actions}
      />
      {anyTeamModule && !id && (
        <div className="enterprise-card p-5">
          <p className="text-sm font-bold text-foreground">Your account is not linked to an employee record</p>
          <p className="mt-1 text-sm text-muted-foreground">
            Your team and their requests cannot be shown until it is. Ask HR to link your account.
          </p>
        </div>
      )}
      {id && (has.leave || has.time) && (
        <DutyDecisionBar
          duties={[
            ...(has.leave ? [{
              count: derive(leave, (l) => l.length), source: 'leave requests', action: 'Review leave', href: '/leave/approvals',
              one: 'leave request is waiting on you', many: 'leave requests are waiting on you',
            }] : []),
            ...(has.time ? [{
              count: derive(overtime, (o) => o.length), source: 'overtime', action: 'Review overtime', href: '/time-attendance/overtime',
              one: 'overtime request is waiting on you', many: 'overtime requests are waiting on you',
            }] : []),
          ]}
          settled="Your team has no requests outstanding."
        />
      )}
      <PanelGrid>
        {id && has.leave && (
          <ListCard
            title="Leave requests" rows={derive(leave, (l) => l.map((r) => ({
              id: String(r.id), primary: r.employeeName || 'Name not recorded',
              secondary: [r.leaveTypeName, dates(r)].filter(Boolean).join(' · '),
            })))}
            empty="No leave requests are waiting on you." href="/leave/approvals" action="Review leave"
          />
        )}
        {id && has.time && (
          <ListCard
            title="Overtime requests" rows={derive(overtime, (list) => list.map((o) => ({
              id: String(o.id), primary: nameOf(o.employee),
              secondary: [shortDate(o.date), typeof o.hours === 'number' ? `${o.hours} hours` : null].filter(Boolean).join(' · '),
            })))}
            empty="No overtime requests are waiting on you." href="/time-attendance/overtime" action="Review overtime"
          />
        )}
        {id && anyTeamModule && (
          <ListCard
            title="Direct reports" note={reports ? `${reports.length} in your team` : undefined}
            rows={derive(reports, (list) => list.map((r) => ({
              id: String(r.id), primary: nameOf(r), secondary: r.jobTitle || r.department,
              href: has.team ? `/employee/${r.id}` : null,
            })))}
            empty="Nobody reports to you in the employee records."
          />
        )}
        <InternalJobsCard />
        {mayManageProfiles && (
          <CountCard title="Job profiles" count={profiles} label="in the library" href="/job-profiles" action="Open job profiles" />
        )}
      </PanelGrid>
      <QuickLinks
        title="Team tools"
        links={[
          ...(has.leave ? [{ label: 'Leave', href: '/leave' }] : []),
          ...(has.time ? [{ label: 'Time and attendance', href: '/time-attendance' }] : []),
          ...(isFeatureEnabled('SHIFT_SCHEDULING') ? [{ label: 'Shifts', href: '/shift-scheduling' }] : []),
          ...(isFeatureEnabled('TRAINING_MANAGEMENT') ? [{ label: 'Performance', href: '/performance' }] : []),
          ...(isFeatureEnabled('RECOGNITION_REWARDS') ? [{ label: 'Recognition', href: '/engagement/recognition' }] : []),
        ]}
      />
    </div>
  );
}
