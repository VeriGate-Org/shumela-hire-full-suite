import React from 'react';
import { render, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import QuickReports from '../QuickReports';

/**
 * Register #72: these endpoints (applications/interviews/applicants/performance/hiring-trends/
 * executive-summary CSV, bulk ZIP) were always real — the only frontend that called them was
 * ReportingDashboard.tsx, which nothing imported. These pin that the folded-in version actually
 * reaches them.
 */

jest.mock('@/components/Toast', () => ({
  useToast: () => ({ toast: jest.fn() }),
}));

const apiFetch = jest.fn();
jest.mock('@/lib/api-fetch', () => ({
  apiFetch: (...args: unknown[]) => apiFetch(...args),
}));

const REPORT_TYPES = {
  applications: { name: 'Applications Report', description: 'Detailed application data', fields: [] },
  executive: { name: 'Executive Summary', description: 'High-level overview', fields: [] },
  interviews: { name: 'Interviews Report', description: 'Interview records with scores', fields: [] },
};

beforeEach(() => {
  apiFetch.mockReset();
  window.URL.createObjectURL = jest.fn(() => 'blob:mock');
  window.URL.revokeObjectURL = jest.fn();
});

function stubTypes() {
  apiFetch.mockImplementation(async (url: string) => {
    if (url === '/api/reports/types') {
      return { ok: true, json: async () => REPORT_TYPES };
    }
    return { ok: true, blob: async () => new Blob(['csv']) };
  });
}

/** Report name appears twice (the quick-download card and the bulk-export checkbox label), so
 *  every query below is scoped to one of the two panels rather than matching globally. */
function quickReportsPanel() {
  return screen.getByText('Quick reports').closest('div') as HTMLElement;
}
function bulkExportPanel() {
  return screen.getByText('Bulk export').closest('div') as HTMLElement;
}

describe('QuickReports', () => {
  it('renders a card per report type fetched from the backend', async () => {
    stubTypes();
    render(<QuickReports />);

    await waitFor(() => expect(within(quickReportsPanel()).getByText('Applications Report')).toBeInTheDocument());
    expect(within(quickReportsPanel()).getByText('Executive Summary')).toBeInTheDocument();
  });

  it('downloading a report calls the real CSV endpoint for that type', async () => {
    stubTypes();
    render(<QuickReports />);
    await waitFor(() => expect(within(quickReportsPanel()).getByText('Applications Report')).toBeInTheDocument());

    const downloadButtons = within(quickReportsPanel()).getAllByText('Download CSV');
    await userEvent.click(downloadButtons[0]);

    await waitFor(() =>
      expect(apiFetch).toHaveBeenCalledWith(
        expect.stringContaining('/api/reports/applications/csv'),
      ),
    );
  });

  it('register #103: Interviews is the only report type with a Download PDF button, and it calls the real PDF endpoint', async () => {
    stubTypes();
    render(<QuickReports />);
    await waitFor(() => expect(within(quickReportsPanel()).getByText('Interviews Report')).toBeInTheDocument());

    expect(within(quickReportsPanel()).getAllByText('Download PDF')).toHaveLength(1);

    await userEvent.click(within(quickReportsPanel()).getByText('Download PDF'));

    await waitFor(() =>
      expect(apiFetch).toHaveBeenCalledWith(
        expect.stringContaining('/api/reports/interviews/pdf'),
      ),
    );
  });

  it('bulk export is disabled until at least one report type is selected', async () => {
    stubTypes();
    render(<QuickReports />);
    await waitFor(() => expect(within(bulkExportPanel()).getByText('Applications Report')).toBeInTheDocument());

    const exportButton = within(bulkExportPanel()).getByRole('button', { name: /Export as ZIP/ });
    expect(exportButton).toBeDisabled();

    await userEvent.click(within(bulkExportPanel()).getByRole('checkbox', { name: 'Applications Report' }));
    expect(exportButton).not.toBeDisabled();
  });

  it('bulk export posts the selected report types to the real zip endpoint', async () => {
    stubTypes();
    render(<QuickReports />);
    await waitFor(() => expect(within(bulkExportPanel()).getByText('Applications Report')).toBeInTheDocument());

    await userEvent.click(within(bulkExportPanel()).getByRole('checkbox', { name: 'Applications Report' }));
    await userEvent.click(within(bulkExportPanel()).getByRole('button', { name: /Export 1 as ZIP/ }));

    await waitFor(() =>
      expect(apiFetch).toHaveBeenCalledWith(
        '/api/reports/bulk/zip',
        expect.objectContaining({
          method: 'POST',
          body: expect.stringContaining('"applications"'),
        }),
      ),
    );
  });
});
