'use client';

import React, { useEffect, useState } from 'react';
import DistributionStrip from '@/components/record/DistributionStrip';
import { useAuth } from '@/contexts/AuthContext';
import { getMyDashboardData } from '@/services/candidateService';
import type { MyDashboardData } from '@/services/candidateService';
import { getInterviewTypeLabel } from '@/utils/enumLabels';
import { DutyDecisionBar, ListCard, PanelGrid, derive, shortDate, whenLabel } from './desk';
import type { Reading } from './desk';

type Group = 'Submitted' | 'In review' | 'Interview' | 'Offer' | 'Hired' | 'Closed';

const GROUPS: Group[] = ['Submitted', 'In review', 'Interview', 'Offer', 'Hired', 'Closed'];

/**
 * Every application status, in the words a candidate should see. OFFER_PENDING is an offer still
 * being decided inside the organisation, so it reads as "In review" until one is actually made.
 */
const STATUS_GROUP: Record<string, Group> = {
  SUBMITTED: 'Submitted',
  SCREENING: 'In review',
  INTERVIEW_SCHEDULED: 'Interview',
  INTERVIEW_COMPLETED: 'Interview',
  REFERENCE_CHECK: 'In review',
  OFFER_PENDING: 'In review',
  OFFERED: 'Offer',
  OFFER_ACCEPTED: 'Offer',
  OFFER_DECLINED: 'Closed',
  HIRED: 'Hired',
  REJECTED: 'Closed',
  WITHDRAWN: 'Closed',
};

const CLOSED_LABEL: Record<string, string> = {
  OFFER_DECLINED: 'Offer declined',
  REJECTED: 'Not successful',
  WITHDRAWN: 'Withdrawn',
};

export const statusGroup = (status?: string): Group => STATUS_GROUP[status ?? ''] ?? 'In review';

export function groupCounts(applications: Array<{ status?: string }>): Array<{ label: Group; count: number }> {
  return GROUPS.map((label) => ({ label, count: applications.filter((a) => statusGroup(a.status) === label).length }));
}

/** Offers the candidate can answer: sent to them, and not past the expiry date. */
export function openOffers<T extends { status?: string; offerExpiryDate?: string | null }>(offers: T[], now: Date = new Date()): T[] {
  return offers.filter((offer) =>
    (offer.status === 'SENT' || offer.status === 'AWAITING_SIGNATURE')
    && !(offer.offerExpiryDate && new Date(offer.offerExpiryDate) < now));
}

/** The signed-in person's own data: undefined while loading, null when it could not be read. */
export function useMyApplications(): Reading<MyDashboardData> {
  const { user } = useAuth();
  const email = user?.email;
  const [data, setData] = useState<Reading<MyDashboardData>>(undefined);
  useEffect(() => {
    if (!email) return undefined;
    let cancelled = false;
    getMyDashboardData(email).then(
      (value) => { if (!cancelled) setData(value); },
      () => { if (!cancelled) setData(null); },
    );
    return () => {
      cancelled = true;
    };
  }, [email]);
  return data;
}

export interface CandidateDeskProps {
  data: Reading<MyDashboardData>;
  /** What to say when the person has not applied for anything. */
  noApplications: string;
  /** A further panel for this role, beside the others. */
  children?: React.ReactNode;
}

/**
 * Following your own applications: what needs an answer, where each one is, and what is booked.
 * Shared by Applicants and Employees, who use the same My Applications, Interviews and Offers pages.
 */
export default function CandidateDesk({ data, noApplications, children }: CandidateDeskProps) {
  const applications = data && data.applications;
  const interviews = data && data.upcomingInterviews;
  const offers = derive(data && data.offers, (rows) => openOffers(rows));
  const titleOf = new Map((applications ?? []).map((a) => [String(a.id), a.jobTitle as string | undefined]));

  return (
    <>
      <DutyDecisionBar
        duties={[
          {
            count: derive(offers, (o) => o.length), source: 'offers', action: 'View offer', href: '/candidate/offers',
            one: 'offer is waiting for your answer', many: 'offers are waiting for your answer',
          },
          {
            count: derive(interviews, (i) => i.length), source: 'interviews', action: 'View interviews', href: '/candidate/interviews',
            one: 'interview is coming up', many: 'interviews are coming up',
          },
        ]}
        settled="No offer needs an answer and no interview is booked."
      />
      {!!applications?.length && (
        <DistributionStrip
          buckets={groupCounts(applications)}
          footnote={`All ${applications.length} of your applications.`}
        />
      )}
      <PanelGrid>
        <ListCard
          title="Your applications" note={applications?.length ? 'Newest first' : undefined}
          rows={derive(applications, (rows) => rows.map((a) => ({
            id: String(a.id),
            primary: a.jobTitle || 'Role not recorded',
            secondary: [a.department, a.submittedAt ? `applied ${shortDate(a.submittedAt)}` : null].filter(Boolean).join(' · '),
            badge: CLOSED_LABEL[a.status] ?? statusGroup(a.status),
            href: `/candidate/applications?application=${a.id}`,
          })))}
          empty={noApplications} href="/candidate/applications" action="View all"
        />
        <div className="space-y-4 min-w-0">
          <ListCard
            title="Your interviews" note={interviews?.length ? 'Soonest first' : undefined}
            rows={derive(interviews, (rows) => rows.map((i) => ({
              id: String(i.id),
              primary: titleOf.get(String(i.applicationId ?? i.application?.id)) || i.application?.jobTitle || 'Interview',
              secondary: [whenLabel(i.scheduledAt), i.type ? getInterviewTypeLabel(i.type) : null].filter(Boolean).join(' · '),
            })))}
            empty="No interview is booked." href="/candidate/interviews" action="View interviews"
          />
          {children}
        </div>
      </PanelGrid>
    </>
  );
}
