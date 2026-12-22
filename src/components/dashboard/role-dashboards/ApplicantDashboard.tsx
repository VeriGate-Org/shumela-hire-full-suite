'use client';

import React from 'react';
import IdentityBand from '@/components/record/IdentityBand';
import { useAuth } from '@/contexts/AuthContext';
import CandidateDesk, { useMyApplications } from '../CandidateDesk';
import { QuickLinks } from '../desk';
import type { RoleDashboardViewProps } from '../desk';

/** An outside candidate, following their own applications. */
export default function ApplicantDashboard({ actions, roleLabel }: RoleDashboardViewProps) {
  const { user } = useAuth();
  const data = useMyApplications();
  return (
    <div className="space-y-4">
      <IdentityBand
        eyebrow="Your job search"
        title={user?.name ? `Welcome back, ${user.name.split(' ')[0]}` : roleLabel ?? 'Applicant'}
        subtitle="Your applications, interviews and offers"
        actions={actions}
      />
      <CandidateDesk data={data} noApplications="You have not applied for anything yet. Browse the open jobs to start.">
        <QuickLinks
          links={[
            { label: 'Browse jobs', href: '/candidate/jobs' },
            { label: 'My profile', href: '/candidate/profile' },
            { label: 'My offers', href: '/candidate/offers' },
          ]}
        />
      </CandidateDesk>
    </div>
  );
}
