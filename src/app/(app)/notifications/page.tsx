'use client';

import React, { useCallback, useEffect, useState } from 'react';
import { BellSlashIcon, XMarkIcon } from '@heroicons/react/24/outline';
import PageWrapper from '@/components/PageWrapper';
import IdentityBand from '@/components/record/IdentityBand';
import EmptyState from '@/components/EmptyState';
import ErrorState from '@/components/ErrorState';
import { FormSkeleton } from '@/components/LoadingComponents';
import { Tone, formatRelativeTime, partition, toneFor } from '@/components/chrome/notifications';
import { apiFetch } from '@/lib/api-fetch';

/**
 * Register #130: this page used to be a hardcoded design-system demo (leave requests, payslips,
 * "Dr. Nkosi," water-quality training — content with no relationship to this product) that never
 * called the real notifications API. It's linked directly from the header dropdown's own "View
 * all notifications →" footer, so any real user landed on fabricated content. Rebuilt on the same
 * real data and the same tested, brand-correct tone system (`chrome/notifications.ts`) the
 * dropdown already uses — one shared renderer, not a second invented one.
 */

interface Notification {
  id: string;
  tone: Tone;
  title: string;
  message: string;
  timestamp: Date;
  read: boolean;
  action?: { label: string; href: string };
}

interface BackendNotification {
  id: string | number;
  type?: string;
  title: string;
  message: string;
  createdAt: string;
  isRead?: boolean;
  read?: boolean;
  actionUrl?: string;
  actionLabel?: string;
}

function mapBackendNotification(n: BackendNotification): Notification {
  return {
    id: String(n.id),
    tone: toneFor(n.type),
    title: n.title,
    message: n.message,
    timestamp: new Date(n.createdAt),
    read: n.isRead ?? n.read ?? false,
    action: n.actionUrl ? { label: n.actionLabel || 'View', href: n.actionUrl } : undefined,
  };
}

/** A tone marker, not a severity icon — same convention as the header dropdown. */
const TONE_DOT: Record<Tone, string> = {
  attention: 'bg-accent-pink',
  positive: 'bg-accent-teal',
  neutral: 'bg-transparent',
};

const PAGE_SIZE = 20;

export default function NotificationsPage() {
  const [notifications, setNotifications] = useState<Notification[]>([]);
  const [currentPage, setCurrentPage] = useState(0);
  const [totalPages, setTotalPages] = useState(0);
  const [totalElements, setTotalElements] = useState(0);
  const [unreadCount, setUnreadCount] = useState(0);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);

  const load = useCallback(async (page: number) => {
    try {
      setLoading(true);
      setError(null);
      const [notifRes, countRes] = await Promise.all([
        apiFetch(`/api/notifications?page=${page}&size=${PAGE_SIZE}&sort=createdAt,desc`),
        apiFetch('/api/notifications/unread-count'),
      ]);
      if (!notifRes.ok) throw new Error('Could not load notifications');
      const data = await notifRes.json();
      setNotifications((data.content ?? []).map(mapBackendNotification));
      setTotalPages(data.totalPages ?? 0);
      setTotalElements(data.totalElements ?? 0);
      if (countRes.ok) {
        const countData = await countRes.json();
        setUnreadCount(countData.count ?? 0);
      }
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Could not load notifications');
    } finally {
      setLoading(false);
    }
  }, []);

  useEffect(() => {
    load(currentPage);
  }, [currentPage, load]);

  const markAsRead = async (id: string) => {
    try {
      await apiFetch(`/api/notifications/${id}/read`, { method: 'POST' });
    } catch {
      // Best-effort, same as the header dropdown — the local state update below is what matters
      // to the person looking at the screen.
    }
    setNotifications((prev) => prev.map((n) => (n.id === id ? { ...n, read: true } : n)));
    setUnreadCount((prev) => Math.max(0, prev - 1));
  };

  const markAllAsRead = async () => {
    try {
      await apiFetch('/api/notifications/mark-all-read', { method: 'POST' });
    } catch {
      // Best-effort.
    }
    setNotifications((prev) => prev.map((n) => ({ ...n, read: true })));
    setUnreadCount(0);
  };

  const dismiss = async (id: string) => {
    const wasUnread = notifications.find((n) => n.id === id)?.read === false;
    try {
      await apiFetch(`/api/notifications/${id}`, { method: 'DELETE' });
    } catch {
      // Best-effort.
    }
    setNotifications((prev) => prev.filter((n) => n.id !== id));
    if (wasUnread) setUnreadCount((prev) => Math.max(0, prev - 1));
  };

  const { unread, earlier } = partition(notifications);

  const row = (notification: Notification, isUnread: boolean) => (
    <div
      key={notification.id}
      className={`grid grid-cols-[auto_1fr_auto] items-start gap-3 border-b border-border px-4 py-4 last:border-b-0 ${
        isUnread ? 'bg-surface-gold shadow-[inset_2px_0_0_var(--cta)]' : ''
      }`}
    >
      <span
        aria-hidden="true"
        className={`mt-1.5 h-1.5 w-1.5 shrink-0 rounded-full ${
          isUnread && notification.tone === 'neutral' ? 'bg-cta' : TONE_DOT[notification.tone]
        }`}
      />

      <button
        type="button"
        onClick={() => isUnread && markAsRead(notification.id)}
        className="min-w-0 text-left focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-ring rounded-control"
      >
        <span className="block text-sm font-semibold leading-snug text-foreground">
          {notification.title}
        </span>
        <span className="mt-0.5 block text-sm leading-snug text-muted-foreground">
          {notification.message}
        </span>
        <span className="mt-1.5 flex items-center gap-3 text-xs text-muted-foreground">
          <span>{formatRelativeTime(notification.timestamp)}</span>
          {notification.action && (
            <a
              href={notification.action.href}
              onClick={(e) => e.stopPropagation()}
              className="font-medium text-link hover:text-link-hover"
            >
              {notification.action.label}
            </a>
          )}
        </span>
      </button>

      <button
        type="button"
        onClick={() => dismiss(notification.id)}
        aria-label={`Dismiss ${notification.title}`}
        className="rounded-control p-1 text-muted-foreground transition-colors hover:bg-muted hover:text-foreground focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-ring"
      >
        <XMarkIcon className="h-4 w-4" />
      </button>
    </div>
  );

  return (
    <PageWrapper>
      <IdentityBand
        eyebrow="Communication"
        title="Notifications"
        subtitle={unreadCount > 0 ? `${unreadCount} unread` : 'All caught up'}
      />

      <div className="enterprise-card overflow-hidden">
        <div className="flex items-center justify-between gap-2 border-b border-border px-4 py-3">
          <h3 className="text-sm font-semibold text-foreground">All notifications</h3>
          {unreadCount > 0 && (
            <button
              type="button"
              onClick={markAllAsRead}
              className="rounded-control px-1 py-0.5 text-xs font-medium text-link hover:text-link-hover focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-ring"
            >
              Mark all read
            </button>
          )}
        </div>

        {loading ? (
          <div className="p-6">
            <FormSkeleton />
          </div>
        ) : error ? (
          <div className="p-6">
            <ErrorState message={error} onRetry={() => load(currentPage)} />
          </div>
        ) : notifications.length === 0 ? (
          <div className="px-4 py-12">
            <EmptyState icon={BellSlashIcon} title="No notifications" description="You're all caught up" />
          </div>
        ) : (
          <>
            {unread.map((notification) => row(notification, true))}
            {earlier.length > 0 && (
              <div className="border-b border-border bg-muted px-4 py-1.5 text-[11px] font-medium uppercase tracking-wider text-muted-foreground">
                Earlier
              </div>
            )}
            {earlier.map((notification) => row(notification, false))}
          </>
        )}

        {totalPages > 1 && (
          <div className="flex items-center justify-between border-t border-border bg-muted/40 px-4 py-3 text-[0.6875rem] text-muted-foreground">
            <span>
              Showing {currentPage * PAGE_SIZE + 1}–{Math.min((currentPage + 1) * PAGE_SIZE, totalElements)} of{' '}
              {totalElements}
            </span>
            <span className="flex items-center gap-2">
              <button
                type="button"
                onClick={() => setCurrentPage((p) => Math.max(0, p - 1))}
                disabled={currentPage === 0}
                className="rounded-full border border-border px-3 py-1 font-extrabold disabled:opacity-40"
              >
                Previous
              </button>
              <button
                type="button"
                onClick={() => setCurrentPage((p) => Math.min(totalPages - 1, p + 1))}
                disabled={currentPage >= totalPages - 1}
                className="rounded-full border border-border px-3 py-1 font-extrabold disabled:opacity-40"
              >
                Next
              </button>
            </span>
          </div>
        )}
      </div>
    </PageWrapper>
  );
}
