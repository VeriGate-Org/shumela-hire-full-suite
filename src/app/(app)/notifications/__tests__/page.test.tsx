import React from 'react';
import { render, screen, waitFor, fireEvent } from '@testing-library/react';
import NotificationsPage from '../page';

/**
 * Register #130: this page used to be a hardcoded design-system demo unrelated to the product
 * (leave requests, payslips, "Dr. Nkosi," water-quality training), reachable from the real
 * header dropdown's "View all notifications →" link, and never called the real API. These pin
 * that it now renders real, paginated data through the same tone system the dropdown uses, and
 * that none of the old demo/mock content survives.
 */

const pageHeading = new Proxy({} as Record<string, jest.Mock>, {
  get: (target, key: string) => (target[key] ??= jest.fn()),
});
jest.mock('@/contexts/PageHeadingContext', () => ({
  usePageHeading: () => pageHeading,
}));

const mockApiFetch = jest.fn();
jest.mock('@/lib/api-fetch', () => ({
  apiFetch: (...args: unknown[]) => mockApiFetch(...args),
}));

function ok(body: unknown) {
  return Promise.resolve({ ok: true, status: 200, json: () => Promise.resolve(body) });
}

const PAGE_1 = {
  content: [
    {
      id: 'n-1',
      type: 'OFFER_ACCEPTED',
      title: 'Offer accepted',
      message: 'Thandiwe Mokoena accepted the offer for Investment Analyst.',
      createdAt: '2026-12-27T09:00:00',
      isRead: false,
      actionUrl: '/offers/off-1',
      actionLabel: 'View offer',
    },
    {
      id: 'n-2',
      type: 'APPLICATION_SUBMITTED',
      title: 'New application',
      message: 'A new application was submitted for Legal Advisor.',
      createdAt: '2026-12-20T09:00:00',
      isRead: true,
    },
  ],
  totalPages: 2,
  totalElements: 25,
};

function stub(overrides: Record<string, unknown> = {}, unreadCount = 1) {
  mockApiFetch.mockImplementation((url: string, init?: RequestInit) => {
    if (url.startsWith('/api/notifications?') && (!init || init.method === undefined)) {
      return ok({ ...PAGE_1, ...overrides });
    }
    if (url === '/api/notifications/unread-count') return ok({ count: unreadCount });
    if (url.match(/\/api\/notifications\/.+\/read/) && init?.method === 'POST') return ok({ success: true });
    if (url === '/api/notifications/mark-all-read' && init?.method === 'POST') return ok({ success: true });
    if (url.match(/\/api\/notifications\/[^/]+$/) && init?.method === 'DELETE') return ok({ success: true });
    return ok({});
  });
}

beforeEach(() => {
  mockApiFetch.mockReset();
});

describe('NotificationsPage', () => {
  it('fetches and renders real notifications, not mock content', async () => {
    stub();
    render(<NotificationsPage />);

    await screen.findByText('Offer accepted');
    expect(screen.getByText(/Thandiwe Mokoena accepted the offer/)).toBeInTheDocument();
    expect(screen.getByText('New application')).toBeInTheDocument();
  });

  it('does not contain any of the old unrelated demo content', async () => {
    stub();
    render(<NotificationsPage />);

    await screen.findByText('Offer accepted');
    expect(screen.queryByText(/leave request/i)).not.toBeInTheDocument();
    expect(screen.queryByText(/payslip/i)).not.toBeInTheDocument();
    expect(screen.queryByText(/water.quality/i)).not.toBeInTheDocument();
    expect(screen.queryByText(/Dr\. Nkosi/)).not.toBeInTheDocument();
    expect(screen.queryByText('Global Search')).not.toBeInTheDocument();
    expect(screen.queryByText('Interactive Overlay Demos')).not.toBeInTheDocument();
  });

  it('requests the real backend list and unread-count endpoints', async () => {
    stub();
    render(<NotificationsPage />);

    await waitFor(() => expect(mockApiFetch).toHaveBeenCalledWith(
      '/api/notifications?page=0&size=20&sort=createdAt,desc',
    ));
    await waitFor(() => expect(mockApiFetch).toHaveBeenCalledWith('/api/notifications/unread-count'));
  });

  it('shows real pagination and requests the next page', async () => {
    stub();
    render(<NotificationsPage />);

    await screen.findByText(/Showing 1–20 of 25/);
    fireEvent.click(screen.getByText('Next'));

    await waitFor(() => expect(mockApiFetch).toHaveBeenCalledWith(
      '/api/notifications?page=1&size=20&sort=createdAt,desc',
    ));
  });

  it('marks all as read', async () => {
    stub();
    render(<NotificationsPage />);

    await screen.findByText('Mark all read');
    fireEvent.click(screen.getByText('Mark all read'));

    await waitFor(() => expect(mockApiFetch).toHaveBeenCalledWith(
      '/api/notifications/mark-all-read',
      expect.objectContaining({ method: 'POST' }),
    ));
  });

  it('dismisses a notification', async () => {
    stub();
    render(<NotificationsPage />);

    await screen.findByText('Offer accepted');
    fireEvent.click(screen.getByLabelText('Dismiss Offer accepted'));

    await waitFor(() => expect(mockApiFetch).toHaveBeenCalledWith(
      '/api/notifications/n-1',
      expect.objectContaining({ method: 'DELETE' }),
    ));
    await waitFor(() => expect(screen.queryByText('Offer accepted')).not.toBeInTheDocument());
  });

  it('shows the empty state when there are no notifications', async () => {
    stub({ content: [], totalPages: 0, totalElements: 0 }, 0);
    render(<NotificationsPage />);

    await screen.findByText('No notifications');
    expect(screen.getByText("You're all caught up")).toBeInTheDocument();
  });

  it('shows an error state with retry when the fetch fails', async () => {
    mockApiFetch.mockImplementation((url: string) => {
      if (url.startsWith('/api/notifications?')) return Promise.resolve({ ok: false, status: 500 });
      return ok({ count: 0 });
    });
    render(<NotificationsPage />);

    await screen.findByText('Could not load notifications');
  });
});
