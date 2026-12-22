'use client';

import React, { useEffect, useState } from 'react';
import Link from 'next/link';
import { apiFetch } from '@/lib/api-fetch';
import { useFeatureGate } from '@/contexts/FeatureGateContext';
import IdentityBand from '@/components/record/IdentityBand';

interface HrAdministratorDashboardProps {
  roleLabel?: string;
  actions?: React.ReactNode;
  selectedTimeframe: string;
  onTimeframeChange: (timeframe: string) => void;
}

/** Undefined while loading, null when the count could not be read. */
type Count = number | null | undefined;

async function read(path: string, pick: (body: any) => unknown): Promise<number | null> {
  try {
    const response = await apiFetch(path);
    if (!response.ok) return null;
    const value = pick(await response.json());
    return typeof value === 'number' ? value : null;
  } catch {
    return null;
  }
}

const lengthOf = (body: any) => (Array.isArray(body) ? body.length : null);

/** The five things an HR Administrator coordinates, each with what is outstanding and a way in. */
export default function HrAdministratorDashboard({ actions, roleLabel }: HrAdministratorDashboardProps) {
  const { isFeatureEnabled } = useFeatureGate();
  const onboarding = isFeatureEnabled('EMPLOYEE_SELF_SERVICE');
  const [counts, setCounts] = useState<Record<string, Count>>({});

  useEffect(() => {
    let cancelled = false;
    const load = (key: string, path: string, pick: (body: any) => unknown) =>
      read(path, pick).then((value) => {
        if (!cancelled) setCounts((previous) => ({ ...previous, [key]: value }));
      });
    void load('postings', '/api/requisitions?status=APPROVED&size=1', (b) => b?.totalElements ?? b?.page?.totalElements);
    void load('interviews', '/api/interviews/summary', (b) => b?.nextSevenDays);
    void load('references', '/api/reference-checks/needs-follow-up', lengthOf);
    void load('offers', '/api/offers/summary', (b) => (b?.countsByStatus ? b.countsByStatus.APPROVED ?? 0 : null));
    if (onboarding) {
      void load('starters', '/api/onboarding/new-starters', (b) =>
        Array.isArray(b) ? b.filter((s) => !s.checklistId).length : null);
    }
    return () => {
      cancelled = true;
    };
  }, [onboarding]);

  const cards = [
    { key: 'postings', title: 'Job postings', label: 'approved requisitions', href: '/requisitions', action: 'View requisitions' },
    { key: 'interviews', title: 'Interviews', label: 'in the next 7 days', href: '/interviews', action: 'Open schedule' },
    { key: 'references', title: 'Reference checks', label: 'need a follow-up', href: '/applications', action: 'Open applications' },
    { key: 'offers', title: 'Offer packs', label: 'approved, ready to send', href: '/offers', action: 'Open offers' },
    ...(onboarding
      ? [{ key: 'starters', title: 'New starters', label: 'without an onboarding checklist', href: '/onboarding', action: 'Open onboarding' }]
      : []),
  ];

  return (
    <div className="space-y-4">
      <IdentityBand
        eyebrow="Your desk"
        title={roleLabel ?? 'HR Administrator'}
        subtitle="Postings, interviews, checks, offer packs and day one"
        actions={actions}
      />
      <div className="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-3 gap-4">
        {cards.map((card) => {
          const count = counts[card.key];
          return (
            <section key={card.key} aria-label={card.title} className="enterprise-card p-5 flex flex-col gap-3">
              <h2 className="text-[0.8125rem] font-extrabold text-foreground">{card.title}</h2>
              <p className="text-sm text-muted-foreground">
                {count === undefined ? (
                  'Loading…'
                ) : count === null ? (
                  'Count unavailable'
                ) : (
                  <>
                    <b className="text-2xl font-extrabold text-foreground tabular-nums">{count}</b> {card.label}
                  </>
                )}
              </p>
              <Link href={card.href} className="mt-auto text-xs font-semibold text-primary hover:underline">
                {card.action}
              </Link>
            </section>
          );
        })}
      </div>
    </div>
  );
}
