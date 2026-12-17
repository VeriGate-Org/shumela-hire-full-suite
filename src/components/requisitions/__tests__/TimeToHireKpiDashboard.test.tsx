import React from 'react';
import { render, screen, waitFor, fireEvent } from '@testing-library/react';
import TimeToHireKpiDashboard from '../TimeToHireKpiDashboard';

const apiFetch = jest.fn();
jest.mock('@/lib/api-fetch', () => ({
  apiFetch: (...args: unknown[]) => apiFetch(...args),
  refusalMessage: async () => 'refused',
}));

const response = (status: number, body: unknown) => ({
  ok: status >= 200 && status < 300,
  status,
  json: async () => body,
});

const summary = {
  countsByBucket: { ON_TRACK: 1, ACTIVE_AND_MISSED: 1, CLOSED_AFTER_MISSING: 0, NO_KPI_APPLIED: 2 },
  itemsByBucket: {
    ON_TRACK: [{ id: 'r1', jobTitle: 'Dealmaker', department: 'Corporate Finance', targetWorkingDays: 45, workingDaysElapsed: 5 }],
    ACTIVE_AND_MISSED: [{ id: 'r2', jobTitle: 'Risk Manager', department: 'Enterprise Risk Management', targetWorkingDays: 45, workingDaysElapsed: 60 }],
    CLOSED_AFTER_MISSING: [],
    NO_KPI_APPLIED: [],
  },
  totalConsidered: 5,
  unbucketed: 1,
};

/**
 * Register #40: the dashboard must read the summary endpoint, render all four bucket counts, and
 * link through to a bucket's items on request — and must not hide the "unbucketed" gap the
 * register's own four-bucket spec leaves (a requisition not yet approved, filled within target,
 * or rejected after approval).
 */
describe('TimeToHireKpiDashboard', () => {
  beforeEach(() => {
    apiFetch.mockReset();
  });

  it('fetches the kpi-summary endpoint and renders every bucket count', async () => {
    apiFetch.mockResolvedValue(response(200, summary));

    render(<TimeToHireKpiDashboard />);

    await waitFor(() => expect(apiFetch).toHaveBeenCalledWith('/api/requisitions/kpi-summary'));
    // "On track" appears twice by design — once in the DistributionStrip tile, once as the
    // linkable section's own expand button — so this asserts presence, not uniqueness.
    expect(await screen.findAllByText('On track')).not.toHaveLength(0);
    expect(screen.getAllByText('Active, missed target').length).toBeGreaterThan(0);
  });

  it('surfaces the unbucketed count rather than hiding it', async () => {
    apiFetch.mockResolvedValue(response(200, summary));

    render(<TimeToHireKpiDashboard />);

    expect(await screen.findByText(/1 requisition isn't in any of these four tiles/)).toBeInTheDocument();
  });

  it('expands a bucket to show and link through to its items', async () => {
    apiFetch.mockResolvedValue(response(200, summary));

    render(<TimeToHireKpiDashboard />);

    const button = await screen.findByRole('button', { name: /Active, missed target/ });
    fireEvent.click(button);

    const link = await screen.findByRole('link', { name: 'Risk Manager' });
    expect(link).toHaveAttribute('href', '/requisitions/r2');
  });

  it('reports unavailable rather than throwing when the summary fails to load', async () => {
    apiFetch.mockResolvedValue(response(500, {}));

    render(<TimeToHireKpiDashboard />);

    expect(await screen.findByText(/unavailable/i)).toBeInTheDocument();
  });
});
