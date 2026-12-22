import React from 'react';
import { render, screen, waitFor } from '@testing-library/react';
import { CountCard, DutyDecisionBar, ListCard, useReading, whenLabel } from '../desk';
import type { Duty, Reading } from '../desk';
import { groupCounts, openOffers, statusGroup } from '../CandidateDesk';
import { openRoles } from '../InternalJobsCard';
import { sortInterviews } from '../role-dashboards/InterviewerDashboard';
import type { AssignedInterview } from '../role-dashboards/InterviewerDashboard';
import { DASHBOARD_ACTION } from '../dashboardAction';
import { rolePermissions } from '@/config/permissions';

const apiFetch = jest.fn();
jest.mock('@/lib/api-fetch', () => ({ apiFetch: (...args: unknown[]) => apiFetch(...args) }));
jest.mock('next/navigation', () => ({ useRouter: () => ({ push: jest.fn() }) }));

const NOW = new Date('2026-12-22T12:00:00');

describe('a figure that could not be read is never shown as zero', () => {
  it('says so on a card and on a list', () => {
    render(<><CountCard title="Users" count={null} label="with an account" /><ListCard title="Offers" rows={null} empty="None" /></>);
    expect(screen.getByRole('region', { name: 'Users' })).toHaveTextContent('Count unavailable');
    expect(screen.getByRole('region', { name: 'Offers' })).toHaveTextContent('could not be loaded');
  });

  function Probe() {
    const value = useReading<number>('/api/x', (b) => b.count);
    return <p>{value === undefined ? 'loading' : value === null ? 'unavailable' : `value ${value}`}</p>;
  }

  it.each([
    ['a refusal', { ok: false }, 'unavailable'],
    ['a body without the figure', { ok: true, json: async () => ({}) }, 'unavailable'],
    ['a real zero', { ok: true, json: async () => ({ count: 0 }) }, 'value 0'],
  ])('reads %s', async (_name, response, expected) => {
    apiFetch.mockResolvedValueOnce(response);
    render(<Probe />);
    await waitFor(() => expect(screen.getByText(expected)).toBeInTheDocument());
  });
});

describe('what is waiting on this person', () => {
  const duty = (count: Reading<number>, source: string): Duty => ({
    count, source, one: `${source} is waiting`, many: `${source}s are waiting`, action: `Open ${source}`, href: '/x',
  });
  const show = (...duties: Duty[]) => render(<DutyDecisionBar duties={duties} settled="All clear." />);

  it('leads with the first duty and mentions the rest', () => {
    show(duty(1, 'approval'), duty(0, 'offer'), duty(3, 'posting'));
    expect(screen.getByText('1 approval is waiting.')).toBeInTheDocument();
    expect(screen.getByText('Also: 3 postings are waiting.')).toBeInTheDocument();
    expect(screen.getAllByRole('button').map((b) => b.textContent)).toEqual(['Open approval', 'Open posting']);
  });

  it('does not say nothing is waiting when a source failed', () => {
    show(duty(0, 'approval'), duty(null, 'offer'));
    expect(screen.queryByText('Nothing is waiting on you.')).not.toBeInTheDocument();
    expect(screen.getByText('Could not be checked: offer.')).toBeInTheDocument();
  });

  it('says nothing until every source has answered', () => {
    const { container } = show(duty(0, 'approval'), duty(undefined, 'offer'));
    expect(container).toBeEmptyDOMElement();
  });

  it('settles only when every source answered zero', () => {
    show(duty(0, 'approval'));
    expect(screen.getByText('Nothing is waiting on you.')).toBeInTheDocument();
  });
});

describe('a candidate’s own applications', () => {
  it('counts every status once, so the groups add up to the total', () => {
    const all = ['SUBMITTED', 'SCREENING', 'INTERVIEW_SCHEDULED', 'INTERVIEW_COMPLETED', 'REFERENCE_CHECK', 'OFFER_PENDING',
      'OFFERED', 'OFFER_ACCEPTED', 'OFFER_DECLINED', 'HIRED', 'REJECTED', 'WITHDRAWN'].map((status) => ({ status }));
    expect(groupCounts(all).reduce((sum, g) => sum + g.count, 0)).toBe(all.length);
  });

  it('does not reveal an offer that has not been made', () => {
    expect(statusGroup('OFFER_PENDING')).toBe('In review');
    const offers = [{ status: 'DRAFT' }, { status: 'PENDING_APPROVAL' }, { status: 'APPROVED' }, { status: 'SENT' },
      { status: 'AWAITING_SIGNATURE' }, { status: 'SENT', offerExpiryDate: '2026-12-20T00:00:00' }];
    expect(openOffers(offers, NOW)).toEqual([{ status: 'SENT' }, { status: 'AWAITING_SIGNATURE' }]);
  });
});

it('lists only internal vacancies that can still be applied for, including on the closing day', () => {
  const roles = [
    { id: 1, status: 'PUBLISHED' }, { id: 2, status: 'PUBLISHED', closingDate: '2026-12-22T00:00:00' },
    { id: 3, status: 'PUBLISHED', closingDate: '2026-12-21T00:00:00' }, { id: 4, status: 'EXPIRED' },
  ];
  expect(openRoles(roles, NOW).map((r) => r.id)).toEqual([1, 2]);
});

it('separates interviews to come, to close off, and to write up', () => {
  const row = (id: string, status: string, scheduledAt: string, feedbackOwed = false): AssignedInterview =>
    ({ id, status, scheduledAt, durationMinutes: 60, lead: true, feedbackOwed });
  const sorted = sortInterviews([
    row('running', 'SCHEDULED', '2026-12-22T11:30:00'), row('tomorrow', 'RESCHEDULED', '2026-12-23T09:00:00'),
    row('past', 'SCHEDULED', '2026-12-21T09:00:00'), row('done', 'COMPLETED', '2026-12-20T09:00:00', true),
    row('written', 'COMPLETED', '2026-12-19T09:00:00'), row('off', 'CANCELLED', '2026-12-24T09:00:00'),
  ], NOW);
  expect(sorted.upcoming.map((i) => i.id)).toEqual(['running', 'tomorrow']);
  expect(sorted.notCompleted.map((i) => i.id)).toEqual(['past']);
  expect(sorted.feedbackOwed.map((i) => i.id)).toEqual(['done']);
});

it('names today and tomorrow', () => {
  expect(whenLabel('2026-12-22T15:00:00', NOW)).toMatch(/^Today, /);
  expect(whenLabel('2026-12-23T15:00:00', NOW)).toMatch(/^Tomorrow, /);
  expect(whenLabel(null, NOW)).toBe('Time not set');
});

it('offers each role only an action it holds the permission for', () => {
  for (const [role, action] of Object.entries(DASHBOARD_ACTION)) {
    if (action?.permission) expect(rolePermissions[role as keyof typeof rolePermissions]).toContain(action.permission);
  }
  expect(DASHBOARD_ACTION.EXECUTIVE).toBeNull();
});
