import React from 'react';
import { render, screen, waitFor, fireEvent } from '@testing-library/react';
import NotificationsPanel from '../NotificationsPanel';

/**
 * Register #130 (PR B): this panel used to carry its own independent icon/color switch —
 * hardcoded gray/red/green/orange, a couple of classes only coincidentally resolving to brand
 * colors via a global Tailwind remap — a third, divergent classification alongside the real one
 * (`chrome/notifications.ts`, used by the header dropdown and the full notifications page) and
 * the dead backend one. These pin that it now renders through the same shared tone system, and
 * that the previously dead "View all notifications →" button (no `onClick`, no `href`) is now a
 * real link.
 */

const mockApiFetch = jest.fn();
jest.mock('@/lib/api-fetch', () => ({
  apiFetch: (...args: unknown[]) => mockApiFetch(...args),
}));

function ok(body: unknown) {
  return Promise.resolve({ ok: true, status: 200, json: () => Promise.resolve(body) });
}

function notification(overrides: Record<string, unknown> = {}) {
  return {
    id: 1,
    title: 'Offer accepted',
    message: 'Thandiwe Mokoena accepted the offer for Investment Analyst.',
    type: 'OFFER_ACCEPTED',
    channel: 'EMAIL',
    createdAt: new Date(Date.now() - 60_000).toISOString(),
    isRead: false,
    ...overrides,
  };
}

beforeEach(() => {
  mockApiFetch.mockReset();
});

describe('NotificationsPanel', () => {
  it('fetches and renders real notifications', async () => {
    mockApiFetch.mockResolvedValue(ok({ content: [notification()] }));
    render(<NotificationsPanel />);

    await screen.findByText('Offer accepted');
    expect(screen.getByText(/Thandiwe Mokoena accepted the offer/)).toBeInTheDocument();
  });

  it('shows the unread count and marks all unread', async () => {
    mockApiFetch.mockResolvedValue(ok({
      content: [notification({ id: 1 }), notification({ id: 2, isRead: true })],
    }));
    render(<NotificationsPanel />);

    await screen.findByText('1 unread');
  });

  it('marks a notification as read on click, via the real endpoint', async () => {
    mockApiFetch.mockImplementation((url: string, init?: RequestInit) => {
      if (url.includes('/read')) return ok({ success: true });
      return ok({ content: [notification()] });
    });
    render(<NotificationsPanel />);

    const row = await screen.findByText('Offer accepted');
    fireEvent.click(row);

    await waitFor(() => expect(mockApiFetch).toHaveBeenCalledWith(
      '/api/notifications/1/read',
      expect.objectContaining({ method: 'POST' }),
    ));
  });

  it('uses the shared tone system, not its own color/icon switch — an attention type gets the pink dot', async () => {
    mockApiFetch.mockResolvedValue(ok({
      content: [notification({ type: 'APPLICATION_REJECTED', isRead: true })],
    }));
    const { container } = render(<NotificationsPanel />);

    await screen.findByText('Offer accepted');
    expect(container.querySelector('.bg-accent-pink')).toBeInTheDocument();
  });

  it('a positive type gets the teal dot', async () => {
    mockApiFetch.mockResolvedValue(ok({
      content: [notification({ type: 'OFFER_ACCEPTED', isRead: true })],
    }));
    const { container } = render(<NotificationsPanel />);

    await screen.findByText('Offer accepted');
    expect(container.querySelector('.bg-accent-teal')).toBeInTheDocument();
  });

  it('shows the empty state when there are no notifications', async () => {
    mockApiFetch.mockResolvedValue(ok({ content: [] }));
    render(<NotificationsPanel />);

    await screen.findByText('No notifications yet.');
  });

  it('"View all notifications" is a real link to /notifications, not a dead button', async () => {
    mockApiFetch.mockResolvedValue(ok({ content: [notification()] }));
    render(<NotificationsPanel limit={1} />);

    const link = await screen.findByText('View all notifications →');
    expect(link).toHaveAttribute('href', '/notifications');
  });

  it('hides the header when showHeader is false', async () => {
    mockApiFetch.mockResolvedValue(ok({ content: [notification()] }));
    render(<NotificationsPanel showHeader={false} />);

    await screen.findByText('Offer accepted');
    expect(screen.queryByText('Recent Notifications')).not.toBeInTheDocument();
  });
});
