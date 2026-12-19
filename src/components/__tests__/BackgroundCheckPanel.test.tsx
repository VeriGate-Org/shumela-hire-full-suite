import React from 'react';
import { render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import BackgroundCheckPanel from '../BackgroundCheckPanel';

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

const CATALOGUE = [
  { code: 'ID_VERIFICATION', name: 'ID Verification', description: 'Verify ID', turnaround: '24 hours', price: 45, currency: 'ZAR' },
  { code: 'CRIMINAL_CHECK', name: 'Criminal Record Check', description: 'SAPS check', turnaround: '5-7 days', price: 120, currency: 'ZAR' },
  { code: 'CREDIT_CHECK', name: 'Credit Check', description: 'Bureau check', turnaround: '24 hours', price: 65, currency: 'ZAR' },
];

// Routes each endpoint to the right canned answer rather than one blanket mock, since the panel
// fires three different GETs on mount (existing checks, the full catalogue, and what this role's
// requisition actually configured).
const mockFetches = (requiredCheckTypes: string[]) => {
  apiFetch.mockImplementation((url: string) => {
    if (url.includes('/check-types')) return Promise.resolve(response(200, CATALOGUE));
    if (url.includes('/required-check-types')) {
      return Promise.resolve(response(200, { requiredCheckTypes: JSON.stringify(requiredCheckTypes) }));
    }
    return Promise.resolve(response(200, []));
  });
};

const renderPanel = () =>
  render(
    <BackgroundCheckPanel
      applicationId="app-1"
      candidateName="Jane Doe"
      candidateEmail="jane@example.com"
      onClose={() => {}}
    />,
  );

describe('BackgroundCheckPanel — register #58 follow-up', () => {
  beforeEach(() => {
    apiFetch.mockReset();
  });

  it('only offers check types the requisition actually configured, not the full provider catalogue', async () => {
    mockFetches(['ID_VERIFICATION']);
    const user = userEvent.setup();

    renderPanel();
    await user.click(await screen.findByRole('button', { name: /new check/i }));

    expect(await screen.findByText('ID Verification')).toBeInTheDocument();
    expect(screen.queryByText('Criminal Record Check')).not.toBeInTheDocument();
    expect(screen.queryByText('Credit Check')).not.toBeInTheDocument();
  });

  it('shows every configured type when several were approved', async () => {
    mockFetches(['ID_VERIFICATION', 'CRIMINAL_CHECK']);
    const user = userEvent.setup();

    renderPanel();
    await user.click(await screen.findByRole('button', { name: /new check/i }));

    expect(await screen.findByText('ID Verification')).toBeInTheDocument();
    expect(screen.getByText('Criminal Record Check')).toBeInTheDocument();
    expect(screen.queryByText('Credit Check')).not.toBeInTheDocument();
  });

  it('says so, rather than showing an empty picker, when nothing was configured at all', async () => {
    mockFetches([]);
    const user = userEvent.setup();

    renderPanel();
    await user.click(await screen.findByRole('button', { name: /new check/i }));

    expect(await screen.findByText(/no check types were configured/i)).toBeInTheDocument();
    expect(screen.queryByText('ID Verification')).not.toBeInTheDocument();
    expect(screen.queryByPlaceholderText(/9501015800088/i)).not.toBeInTheDocument();
  });

  it('has no ID number field anywhere — the backend resolves it, never the reviewer', async () => {
    mockFetches(['ID_VERIFICATION']);
    const user = userEvent.setup();

    renderPanel();
    await user.click(await screen.findByRole('button', { name: /new check/i }));
    await screen.findByText('ID Verification');

    expect(screen.queryByPlaceholderText(/id number/i)).not.toBeInTheDocument();
    expect(screen.queryByLabelText(/id number/i)).not.toBeInTheDocument();
  });

  it('starts with nothing checked — staff choose what to run, nothing is pre-selected', async () => {
    mockFetches(['ID_VERIFICATION', 'CRIMINAL_CHECK']);
    const user = userEvent.setup();

    renderPanel();
    await user.click(await screen.findByRole('button', { name: /new check/i }));
    await screen.findByText('ID Verification');

    const checkboxes = screen.getAllByRole('checkbox');
    expect(checkboxes.length).toBeGreaterThan(0);
    for (const checkbox of checkboxes) {
      expect(checkbox).not.toBeChecked();
    }
  });

  it('sends no candidateIdNumber when initiating — the backend resolves it itself', async () => {
    mockFetches(['ID_VERIFICATION']);
    const user = userEvent.setup();

    renderPanel();
    await user.click(await screen.findByRole('button', { name: /new check/i }));
    await user.click(await screen.findByText('ID Verification'));
    await user.click(screen.getByText(/popia-compliant consent/i));
    apiFetch.mockResolvedValueOnce(response(201, {}));
    await user.click(screen.getByRole('button', { name: /initiate checks/i }));

    const initiateCall = apiFetch.mock.calls.find(([url]) => String(url).includes('/initiate'));
    expect(initiateCall).toBeDefined();
    const sentBody = JSON.parse(initiateCall![1].body);
    expect(sentBody.candidateIdNumber).toBeUndefined();
  });

  it('surfaces a refusal (e.g. no ID number on file) rather than failing silently', async () => {
    mockFetches(['ID_VERIFICATION']);
    const user = userEvent.setup();

    renderPanel();
    await user.click(await screen.findByRole('button', { name: /new check/i }));
    await user.click(await screen.findByText('ID Verification'));
    await user.click(screen.getByText(/popia-compliant consent/i));
    apiFetch.mockResolvedValueOnce(response(400, { error: 'No ID number on file for this candidate.' }));
    await user.click(screen.getByRole('button', { name: /initiate checks/i }));

    expect(await screen.findByText('refused')).toBeInTheDocument();
  });
});
