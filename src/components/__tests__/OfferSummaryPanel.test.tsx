import React from 'react';
import { render, screen } from '@testing-library/react';
import OfferSummaryPanel from '../OfferSummaryPanel';

jest.mock('@/contexts/AuthContext', () => ({
  useAuth: () => ({ user: { role: 'ADMIN' } }),
}));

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
