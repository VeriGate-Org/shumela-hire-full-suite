'use client';

import React from 'react';
import { ListCard, listOf, shortDate, useReading } from './desk';
import type { ListRow } from './desk';

interface InternalRole {
  id: string | number;
  title?: string;
  department?: string;
  location?: string;
  status?: string;
  closingDate?: string;
}

/** Open to apply: published, and the closing date (if any) has not passed. The closing day counts. */
export function openRoles(roles: InternalRole[], now: Date = new Date()): InternalRole[] {
  const startOfToday = new Date(now);
  startOfToday.setHours(0, 0, 0, 0);
  return roles.filter((role) => {
    if (role.status !== 'PUBLISHED') return false;
    if (!role.closingDate) return true;
    const closes = new Date(role.closingDate);
    return Number.isNaN(closes.getTime()) || closes >= startOfToday;
  });
}

/** Vacancies open to people already in the organisation, from the internal jobs board. */
export default function InternalJobsCard() {
  const rows = useReading<ListRow[]>('/api/ads/internal/board', (body) => {
    const roles = listOf<InternalRole>((body?.data ?? body)?.roles);
    return roles && openRoles(roles).map((role) => ({
      id: String(role.id),
      primary: role.title || 'Untitled role',
      secondary: [role.department, role.location, role.closingDate ? `closes ${shortDate(role.closingDate)}` : null]
        .filter(Boolean)
        .join(' · '),
    }));
  });
  return (
    <ListCard
      title="Internal vacancies"
      note={rows ? `${rows.length} open` : undefined}
      rows={rows}
      empty="No internal vacancies are open at the moment."
      href="/internal/jobs"
      action="View and apply"
    />
  );
}
