import React from 'react';
import { render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import OfferSummaryPanel from '../OfferSummaryPanel';

jest.mock('@/contexts/AuthContext', () => ({
  useAuth: () => ({ user: { role: 'ADMIN' } }),
}));

// apiFetch resolves an Amplify auth session and a tenant subdomain before it ever reaches
// `fetch`, so stubbing `global.fetch` observes nothing. The module is the seam.
jest.mock('@/lib/api-fetch', () => ({
  apiFetch: jest.fn(),
  refusalMessage: jest.fn(async () => 'refused'),
}));

const { apiFetch } = jest.requireMock('@/lib/api-fetch') as { apiFetch: jest.Mock };

describe('OfferSummaryPanel — no offer yet', () => {
  it('offers to create an offer once the application is eligible', () => {
    render(
      <OfferSummaryPanel offer={null} applicationId="app-1" canCreateOffer />,
    );

    expect(screen.getByRole('link', { name: /create offer/i })).toBeInTheDocument();
  });

  it('hides the control before the application is eligible, rather than letting it fail after a click', () => {
    // The backend (ApplicationLifecycleGuard, REFERENCE_CHECK→OFFER_NEGOTIATION) would refuse an
    // offer this early with a clean 400 — the button used to render anyway, one click into a flow
    // that was already guaranteed to fail.
    render(
      <OfferSummaryPanel offer={null} applicationId="app-1" canCreateOffer={false} />,
    );

    expect(screen.queryByRole('link', { name: /create offer/i })).not.toBeInTheDocument();
    expect(screen.getByText(/reaches reference check/i)).toBeInTheDocument();
  });

  it('defaults to ineligible when the prop is omitted, rather than assuming the control is safe to show', () => {
    render(<OfferSummaryPanel offer={null} applicationId="app-1" />);

    expect(screen.queryByRole('link', { name: /create offer/i })).not.toBeInTheDocument();
  });

  it('shows neither the control nor the explanation once the record is read-only', () => {
    render(
      <OfferSummaryPanel offer={null} applicationId="app-1" canCreateOffer readOnly />,
    );

    expect(screen.queryByRole('link', { name: /create offer/i })).not.toBeInTheDocument();
    expect(screen.queryByText(/reaches reference check/i)).not.toBeInTheDocument();
  });
});

/**
 * Register #126 — rejecting an approval.
 *
 * <p>This action had no test at all, which is part of how it stayed wrong: one click, no
 * confirmation, and a request body of `{ rejectionReason: 'Rejected' }`. `OfferService` persists
 * that literal to `Offer.rejectionReason` and emails it to the offer's creator as the stated
 * reason, so the system reported a decision nobody had articulated.
 */
describe('OfferSummaryPanel — rejecting an approval', () => {
  const pendingApproval = {
    id: 'offer-1',
    status: 'PENDING_APPROVAL',
    requiresApproval: true,
    approvalLevelRequired: 2,
  };

  beforeEach(() => {
    apiFetch.mockReset();
    apiFetch.mockResolvedValue({ ok: true, text: async () => '' });
  });

  it('does not call the API on the click — it asks first', async () => {
    render(<OfferSummaryPanel offer={pendingApproval} applicationId="app-1" />);

    await userEvent.click(screen.getByRole('button', { name: 'Reject' }));

    expect(apiFetch).not.toHaveBeenCalled();
    expect(screen.getByRole('dialog')).toBeInTheDocument();
  });

  it('will not submit until a reason is given', async () => {
    render(<OfferSummaryPanel offer={pendingApproval} applicationId="app-1" />);

    await userEvent.click(screen.getByRole('button', { name: 'Reject' }));

    expect(screen.getByRole('button', { name: /reject offer/i })).toBeDisabled();
  });

  it('sends the reason the user actually typed, not a stand-in', async () => {
    render(<OfferSummaryPanel offer={pendingApproval} applicationId="app-1" />);

    await userEvent.click(screen.getByRole('button', { name: 'Reject' }));
    await userEvent.type(
      screen.getByRole('textbox'),
      'Package exceeds the approved band for this grade',
    );
    await userEvent.click(screen.getByRole('button', { name: /reject offer/i }));

    const [url, init] = apiFetch.mock.calls[0];
    expect(String(url)).toContain('/api/offers/offer-1/reject');
    expect(JSON.parse(init.body)).toEqual({
      rejectionReason: 'Package exceeds the approved band for this grade',
    });
  });

  it('no longer contains the fabricated reason anywhere', async () => {
    render(<OfferSummaryPanel offer={pendingApproval} applicationId="app-1" />);

    await userEvent.click(screen.getByRole('button', { name: 'Reject' }));
    await userEvent.type(screen.getByRole('textbox'), 'Band exceeded');
    await userEvent.click(screen.getByRole('button', { name: /reject offer/i }));

    const [, init] = apiFetch.mock.calls[0];
    expect(init.body).not.toContain('"rejectionReason":"Rejected"');
  });
});
