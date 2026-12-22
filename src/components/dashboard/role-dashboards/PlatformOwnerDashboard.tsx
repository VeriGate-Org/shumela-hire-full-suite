'use client';

import React from 'react';
import IdentityBand from '@/components/record/IdentityBand';
import DecisionBar from '@/components/record/DecisionBar';
import { CardGrid, CountCard, ListCard, derive, listOf, plural, totalOf, useReading } from '../desk';
import type { RoleDashboardViewProps } from '../desk';

interface Tenant { id: string; name?: string; subdomain?: string; status?: string; plan?: string }

const isLive = (tenant: Tenant) => tenant.status === 'ACTIVE' || tenant.status === 'TRIAL';

export default function PlatformOwnerDashboard({ actions, roleLabel }: RoleDashboardViewProps) {
  const tenants = useReading('/api/platform/tenants?page=0&size=200', (b) => {
    const rows = listOf<Tenant>(b);
    return rows && { rows, total: totalOf(b) ?? rows.length };
  });
  const features = useReading('/api/platform/features', (b) => listOf<{ active?: boolean }>(b));
  const stopped = tenants?.rows.filter((tenant) => !isLive(tenant)) ?? [];

  return (
    <div className="space-y-4">
      <IdentityBand
        eyebrow="Platform"
        title={roleLabel ?? 'Platform Owner'}
        subtitle="Every tenant, and the features they can be given"
        actions={actions}
      />
      {tenants === null && <DecisionBar ask="The tenant list could not be loaded." tone="stopped" />}
      {tenants && (
        <DecisionBar
          ask={stopped.length > 0
            ? `${stopped.length} ${plural(stopped.length, 'tenant is', 'tenants are')} not active.`
            : 'Every tenant is active or on trial.'}
          why={stopped.length > 0 ? stopped.slice(0, 5).map((tenant) => tenant.name || tenant.subdomain || tenant.id).join(', ') : undefined}
          tone={stopped.length > 0 ? 'owed' : 'settled'}
        />
      )}
      <CardGrid>
        <CountCard
          title="Tenants" count={derive(tenants, (t) => t.total)} label="in total"
          note={tenants ? `${tenants.rows.filter((tenant) => tenant.status === 'TRIAL').length} on trial` : null}
          href="/platform/tenants" action="Manage tenants"
        />
        <CountCard
          title="Features" count={derive(features, (f) => f.length)} label="in the registry"
          note={features ? `${features.filter((feature) => feature.active === false).length} switched off` : null}
          href="/platform/features" action="Open feature registry"
        />
      </CardGrid>
      <ListCard
        title="Tenants"
        rows={derive(tenants, (t) => t.rows.map((tenant) => ({
          id: String(tenant.id),
          primary: tenant.name || tenant.subdomain || 'Unnamed tenant',
          secondary: [tenant.subdomain, tenant.plan].filter(Boolean).join(' · '),
          badge: tenant.status,
          href: `/platform/tenants/${tenant.id}`,
        })))}
        empty="No tenants have been created." href="/platform/tenants" action="Manage tenants"
      />
    </div>
  );
}
