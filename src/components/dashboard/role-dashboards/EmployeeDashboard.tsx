'use client';

import React from 'react';
import IdentityBand from '@/components/record/IdentityBand';
import { useAuth } from '@/contexts/AuthContext';
import CandidateDesk, { useMyApplications } from '../CandidateDesk';
import InternalJobsCard from '../InternalJobsCard';
import type { RoleDashboardViewProps } from '../desk';

/** An employee views and applies for internal jobs. Interviewing others is the Interviewer role. */
export default function EmployeeDashboard({ actions, roleLabel }: RoleDashboardViewProps) {
  const { user } = useAuth();
  const data = useMyApplications();
  return (
    <div className="space-y-4">
      <IdentityBand
        eyebrow="Internal opportunities"
        title={user?.name ? `Welcome back, ${user.name.split(' ')[0]}` : roleLabel ?? 'Employee'}
        subtitle="Vacancies inside the organisation, and the ones you applied for"
        actions={actions}
      />
      <CandidateDesk data={data} noApplications="You have not applied for an internal vacancy yet.">
        <InternalJobsCard />
      </CandidateDesk>
    </div>
  );
}
