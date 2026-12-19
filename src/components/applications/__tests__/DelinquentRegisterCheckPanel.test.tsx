import React from 'react';
import { render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import DelinquentRegisterCheckPanel from '../DelinquentRegisterCheckPanel';

const apiFetch = jest.fn();
jest.mock('@/lib/api-fetch', () => ({
  apiFetch: (...args: unknown[]) => apiFetch(...args),
}));

const response = (status: number, body: unknown) => ({
  ok: status >= 200 && status < 300,
  status,
  json: async () => body,
});

describe('DelinquentRegisterCheckPanel', () => {
  beforeEach(() => {
    apiFetch.mockReset();
  });

  it('sends the typed ID number and this application to the check endpoint', async () => {
    apiFetch.mockResolvedValue(response(200, { matched: false, idNumber: '8001015800088' }));
    const user = userEvent.setup();

    render(<DelinquentRegisterCheckPanel applicationId="app-1" />);
    await user.type(screen.getByPlaceholderText('Candidate ID number'), '8001015800088');
    await user.click(screen.getByRole('button', { name: /check/i }));

    await waitFor(() =>
      expect(apiFetch).toHaveBeenCalledWith('/api/delinquent-register/check', expect.objectContaining({
        method: 'POST',
        body: JSON.stringify({ idNumber: '8001015800088', applicationId: 'app-1' }),
      })),
    );
  });

  it('reports a clear result as clear, not as an error', async () => {
    apiFetch.mockResolvedValue(response(200, { matched: false, idNumber: '8001015800088' }));
    const user = userEvent.setup();

    render(<DelinquentRegisterCheckPanel applicationId="app-1" />);
    await user.type(screen.getByPlaceholderText('Candidate ID number'), '8001015800088');
    await user.click(screen.getByRole('button', { name: /check/i }));

    expect(await screen.findByText(/clear/i)).toBeInTheDocument();
  });

  // The concrete near-miss this feature exists to prevent: a reviewer resolving a match must
  // never be handed the CV, only the ID document.
  it('on a match, shows only the ID document link — never a CV', async () => {
    apiFetch.mockResolvedValue(response(200, {
      matched: true,
      idNumber: '8001015800088',
      matchedName: 'Jane Doe',
      matchedCategory: 'Fraud',
      matchedReason: 'Invoiced twice for the same work',
      idDocument: { id: 'doc-id', filename: 'id-copy.pdf', url: 'https://files.example.com/id-copy.pdf' },
    }));
    const user = userEvent.setup();

    render(<DelinquentRegisterCheckPanel applicationId="app-1" />);
    await user.type(screen.getByPlaceholderText('Candidate ID number'), '8001015800088');
    await user.click(screen.getByRole('button', { name: /check/i }));

    expect(await screen.findByText('Match found')).toBeInTheDocument();
    expect(screen.getByText('Jane Doe')).toBeInTheDocument();
    const link = screen.getByRole('link', { name: /view id document/i });
    expect(link).toHaveAttribute('href', 'https://files.example.com/id-copy.pdf');
    expect(screen.queryByText(/cv/i)).not.toBeInTheDocument();
  });

  it('carries a failure as an error rather than a silent clear', async () => {
    apiFetch.mockResolvedValue(response(500, {}));
    const user = userEvent.setup();

    render(<DelinquentRegisterCheckPanel applicationId="app-1" />);
    await user.type(screen.getByPlaceholderText('Candidate ID number'), '8001015800088');
    await user.click(screen.getByRole('button', { name: /check/i }));

    expect(await screen.findByText(/could not run/i)).toBeInTheDocument();
    expect(screen.queryByText(/clear/i)).not.toBeInTheDocument();
  });
});
