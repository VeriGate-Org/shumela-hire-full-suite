'use client';

import React from 'react';
import { ListCard, listOf, useReading, whenLabel } from './desk';
import type { ListRow } from './desk';

interface AuditRow {
  id: string;
  entityType?: string;
  action?: string;
  userName?: string;
  details?: string | null;
  timestamp?: string;
}

const words = (value?: string) => (value ?? '').toLowerCase().replace(/_/g, ' ').trim();

/** The latest entries in the audit log. The endpoint admits ADMIN and HR_MANAGER only. */
export default function RecentActivityCard({ href }: { href?: string }) {
  const rows = useReading<ListRow[]>('/api/audit/all?size=5&sort=timestamp&direction=DESC', (body) => {
    const entries = listOf<AuditRow>(body) ?? listOf<AuditRow>(body?.data);
    return entries && entries.map((entry) => {
      const summary = [words(entry.action), words(entry.entityType)].filter(Boolean).join(' ');
      return {
        id: String(entry.id),
        primary: entry.details || summary.charAt(0).toUpperCase() + summary.slice(1) || 'Recorded action',
        secondary: [entry.userName, whenLabel(entry.timestamp)].filter(Boolean).join(' · '),
      };
    });
  });
  return (
    <ListCard
      title="Recent activity"
      note="From the audit log"
      rows={rows}
      empty="Nothing has been recorded yet."
      href={href}
      action={href ? 'Open audit log' : undefined}
    />
  );
}
