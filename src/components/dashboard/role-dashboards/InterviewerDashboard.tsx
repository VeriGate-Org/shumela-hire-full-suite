'use client';

import React from 'react';
import IdentityBand from '@/components/record/IdentityBand';
import { getInterviewRoundLabel, getInterviewTypeLabel } from '@/utils/enumLabels';
import { DutyDecisionBar, ListCard, PanelGrid, derive, listOf, useReading, whenLabel } from '../desk';
import type { ListRow, RoleDashboardViewProps } from '../desk';

export interface AssignedInterview {
  id: string;
  candidateName?: string | null;
  jobTitle?: string | null;
  type?: string | null;
  round?: string | null;
  status: string;
  scheduledAt?: string | null;
  durationMinutes?: number | null;
  location?: string | null;
  meetingRoom?: string | null;
  meetingLink?: string | null;
  lead: boolean;
  feedbackOwed: boolean;
}

const BOOKED = new Set(['SCHEDULED', 'RESCHEDULED', 'IN_PROGRESS']);

/** Splits a person's interviews into what is coming, what they must close off, and feedback owed. */
export function sortInterviews(interviews: AssignedInterview[], now: Date = new Date()) {
  const ends = (i: AssignedInterview) =>
    i.scheduledAt ? new Date(i.scheduledAt).getTime() + (i.durationMinutes ?? 60) * 60_000 : Infinity;
  const booked = interviews.filter((i) => BOOKED.has(i.status));
  return {
    upcoming: booked.filter((i) => ends(i) >= now.getTime()),
    notCompleted: booked.filter((i) => ends(i) < now.getTime()),
    feedbackOwed: interviews.filter((i) => i.feedbackOwed),
  };
}

function toRow(interview: AssignedInterview, action?: ListRow['action']): ListRow {
  const place = interview.meetingRoom || interview.location || (interview.meetingLink ? 'Online' : null);
  return {
    id: interview.id,
    primary: interview.candidateName || 'Candidate name not recorded',
    secondary: [
      interview.jobTitle,
      whenLabel(interview.scheduledAt),
      interview.type ? getInterviewTypeLabel(interview.type) : null,
      interview.round ? getInterviewRoundLabel(interview.round) : null,
      place,
    ].filter(Boolean).join(' · '),
    badge: interview.lead ? undefined : 'Panel',
    action,
  };
}

/** Only the interviews this person conducts. It used to list everyone's. */
export default function InterviewerDashboard({ actions, roleLabel }: RoleDashboardViewProps) {
  const sorted = derive(useReading('/api/interviews/assigned', (b) => listOf<AssignedInterview>(b)), (list) => sortInterviews(list));
  const firstOwed = sorted?.feedbackOwed[0];

  return (
    <div className="space-y-4">
      <IdentityBand
        eyebrow="Your interviews"
        title={roleLabel ?? 'Interviewer'}
        subtitle="Who you are seeing next, and the feedback you still owe"
        actions={actions}
      />
      <DutyDecisionBar
        duties={[
          {
            count: derive(sorted, (s) => s.feedbackOwed.length), source: 'your interviews', action: 'Submit Feedback',
            href: firstOwed ? `/interviews?feedback=${firstOwed.id}` : '/interviews',
            one: 'interview needs your feedback', many: 'interviews need your feedback',
          },
          {
            count: derive(sorted, (s) => s.notCompleted.length), source: 'your interviews', action: 'Open interviews', href: '/interviews',
            one: 'past interview is not marked as completed', many: 'past interviews are not marked as completed',
          },
        ]}
        settled="You have given feedback on every interview you completed."
      />
      <PanelGrid>
        <ListCard
          title="Coming up" note="Soonest first" rows={derive(sorted, (s) => s.upcoming.map((i) => toRow(i)))}
          empty="You have no interviews booked." href="/interviews" action="Open interviews"
        />
        <ListCard
          title="Feedback you owe" rows={derive(sorted, (s) => s.feedbackOwed.map((i) =>
            toRow(i, { label: 'Submit Feedback', href: `/interviews?feedback=${i.id}` })))}
          empty="You do not owe any feedback."
        />
        {!!sorted?.notCompleted.length && (
          <ListCard
            title="Past, not marked as completed" note="Mark as completed before giving feedback"
            rows={sorted.notCompleted.map((i) => toRow(i))} empty="" href="/interviews" action="Open interviews"
          />
        )}
      </PanelGrid>
    </div>
  );
}
