'use client';

import React, { useEffect } from 'react';
import Link from 'next/link';
import { useRouter } from 'next/navigation';
import PageWrapper from '@/components/PageWrapper';
import RoleDashboard from '@/components/dashboard/RoleDashboard';
import { DASHBOARD_ACTION } from '@/components/dashboard/dashboardAction';
import { useAuth } from '@/contexts/AuthContext';

export default function DashboardPage() {
  const { user, isAuthenticated, isLoading, hasPermission } = useAuth();
  const router = useRouter();

  useEffect(() => {
    if (!isLoading && !isAuthenticated) {
      router.replace('/login');
    }
  }, [isLoading, isAuthenticated, router]);

  // Show nothing while auth is loading or redirecting to login. Without a user there is no role to
  // draw a dashboard for, so none is guessed.
  if (isLoading || !isAuthenticated || !user) {
    return (
      <div className="min-h-screen flex items-center justify-center">
        <div className="animate-spin rounded-full h-8 w-8 border-b-2 border-gold-500" />
      </div>
    );
  }

  const action = DASHBOARD_ACTION[user.role];
  const actions = action && (!action.permission || hasPermission(action.permission)) ? (
    <Link
      href={action.href}
      className="inline-flex items-center px-4 py-2 border-2 border-gold-500 text-sm font-medium rounded-full shadow-sm bg-transparent text-gold-500 hover:bg-gold-500 hover:text-violet-950 uppercase tracking-wider focus:outline-none focus:ring-2 focus:ring-offset-2 focus:ring-gold-500/60"
    >
      {action.label}
    </Link>
  ) : undefined;

  return (
    <PageWrapper>
      <RoleDashboard role={user.role} actions={actions} />
    </PageWrapper>
  );
}
