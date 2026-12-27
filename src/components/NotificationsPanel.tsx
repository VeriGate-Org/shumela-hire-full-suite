'use client';

import React, { useState, useEffect, useCallback } from 'react';
import { apiFetch } from '@/lib/api-fetch';
import { Tone, formatRelativeTime, toneFor } from '@/components/chrome/notifications';

interface Notification {
  id: number;
  title: string;
  message: string;
  type: string;
  channel: string;
  createdAt: string;
  isRead: boolean;
  readAt?: string;
  applicationId?: number;
  jobTitle?: string;
}

interface NotificationsPanelProps {
  applicantId?: number;
  limit?: number;
  showHeader?: boolean;
}

/** A tone marker, not a severity icon — the same convention and the same shared, tested
 *  classification (`chrome/notifications.ts`) the header dropdown and the full notifications
 *  page both use. This panel used to carry its own independent icon/color switch (hardcoded
 *  gray/red/green/orange), a third classification alongside those two — register #130. */
const TONE_DOT: Record<Tone, string> = {
  attention: 'bg-accent-pink',
  positive: 'bg-accent-teal',
  neutral: 'bg-muted-foreground',
};

export default function NotificationsPanel({
  applicantId,
  limit = 5,
  showHeader = true
}: NotificationsPanelProps) {
  const [notifications, setNotifications] = useState<Notification[]>([]);
  const [loading, setLoading] = useState(true);
  const [unreadCount, setUnreadCount] = useState(0);

  const loadNotifications = useCallback(async () => {
    try {
      setLoading(true);
      const params = new URLSearchParams({ size: String(limit), sort: 'createdAt,desc' });
      const response = await apiFetch(`/api/notifications?${params}`);
      if (!response.ok) throw new Error(`HTTP ${response.status}`);
      const result = await response.json();
      const content: Notification[] = result.content || [];
      setNotifications(content);
      setUnreadCount(content.filter((n) => !n.isRead).length);
    } catch (error) {
      console.error('Error loading notifications:', error);
    } finally {
      setLoading(false);
    }
  }, [limit]);

  useEffect(() => {
    loadNotifications();
  }, [applicantId, loadNotifications]);

  const handleMarkAsRead = async (notificationId: number) => {
    try {
      await apiFetch(`/api/notifications/${notificationId}/read`, { method: 'POST' });
      setNotifications(prev =>
        prev.map(notification =>
          notification.id === notificationId
            ? { ...notification, isRead: true, readAt: new Date().toISOString() }
            : notification
        )
      );
      setUnreadCount(prev => Math.max(0, prev - 1));
    } catch (error) {
      console.error('Error marking notification as read:', error);
    }
  };

  if (loading) {
    return (
      <div className="flex justify-center items-center py-8">
        <div className="animate-spin rounded-full h-6 w-6 border-b-2 border-gold-500"></div>
      </div>
    );
  }

  if (notifications.length === 0) {
    return (
      <div className="text-center py-8 text-muted-foreground">
        <p>No notifications yet.</p>
        <p className="text-sm">We&apos;ll notify you about important updates to your applications.</p>
      </div>
    );
  }

  return (
    <div className="w-full">
      {showHeader && (
        <div className="flex items-center justify-between mb-4">
          <h3 className="text-lg font-medium text-foreground">
            Recent Notifications
          </h3>
          {unreadCount > 0 && (
            <span className="text-xs font-semibold text-cta-foreground bg-cta px-2 py-0.5 rounded-full tabular-nums">
              {unreadCount} unread
            </span>
          )}
        </div>
      )}

      <div className="space-y-2">
        {notifications.map((notification) => {
          const tone = toneFor(notification.type);
          const isUnread = !notification.isRead;
          return (
            <div
              key={notification.id}
              className={`flex items-start gap-3 p-4 border rounded-control cursor-pointer transition-colors ${
                isUnread
                  ? 'bg-surface-gold border-border shadow-[inset_2px_0_0_var(--cta)] hover:bg-surface-gold/80'
                  : 'bg-card border-border hover:bg-muted/40'
              }`}
              onClick={() => isUnread && handleMarkAsRead(notification.id)}
            >
              <span
                aria-hidden="true"
                className={`mt-2 h-1.5 w-1.5 shrink-0 rounded-full ${
                  isUnread && tone === 'neutral' ? 'bg-cta' : TONE_DOT[tone]
                }`}
              />

              <div className="flex-1 min-w-0">
                <div className="flex items-start justify-between gap-2 mb-1">
                  <h4 className={`text-sm font-medium ${isUnread ? 'text-foreground' : 'text-muted-foreground'}`}>
                    {notification.title}
                  </h4>
                  <span className="text-xs text-muted-foreground shrink-0">
                    {formatRelativeTime(new Date(notification.createdAt))}
                  </span>
                </div>

                <p className={`text-sm mb-2 ${isUnread ? 'text-foreground' : 'text-muted-foreground'}`}>
                  {notification.message.length > 120
                    ? notification.message.substring(0, 120) + '...'
                    : notification.message
                  }
                </p>

                <div className="flex items-center justify-between">
                  <div className="flex items-center gap-3 text-xs text-muted-foreground">
                    <span className="capitalize">{notification.channel.toLowerCase()}</span>
                    {notification.jobTitle && (
                      <>
                        <span>•</span>
                        <span>{notification.jobTitle}</span>
                      </>
                    )}
                  </div>

                  {notification.readAt && (
                    <span className="text-xs text-muted-foreground">
                      Read {formatRelativeTime(new Date(notification.readAt))}
                    </span>
                  )}
                </div>
              </div>
            </div>
          );
        })}
      </div>

      {notifications.length >= limit && (
        <div className="mt-4 text-center">
          <a href="/notifications" className="text-sm font-medium text-link hover:text-link-hover">
            View all notifications →
          </a>
        </div>
      )}
    </div>
  );
}
