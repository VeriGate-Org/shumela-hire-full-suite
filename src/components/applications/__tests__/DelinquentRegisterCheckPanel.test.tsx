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

// The pre-fill GET and the check POST hit different endpoints; tests that don't care about the
// pre-fill answer it with "nothing on file" so it never interferes with what was typed.
const mockPrefill = (idNumber = '') => {
  apiFetch.mockImplementation((url: string) =>
    url.includes('/id-number') ? Promise.resolve(response(200, { idNumber })) : Promise.resolve(response(200, {})),
  );
};

describe('DelinquentRegisterCheckPanel', () => {
  beforeEach(() => {
    apiFetch.mockReset();
  });

  it('pre-fills the ID number from the candidate profile, when one is on file', async () => {
    mockPrefill('8001015800088');

    render(<DelinquentRegisterCheckPanel applicationId="app-1" />);

    await waitFor(() =>
      expect(screen.getByPlaceholderText('Candidate ID number')).toHaveValue('8001015800088'),
    );
  });

  it('leaves the field empty rather than guessing, when nothing is on file', async () => {
    mockPrefill('');

    render(<DelinquentRegisterCheckPanel applicationId="app-1" />);

    await waitFor(() => expect(apiFetch).toHaveBeenCalled());
    expect(screen.getByPlaceholderText('Candidate ID number')).toHaveValue('');
  });

  it('sends the typed ID number and this application to the check endpoint', async () => {
    mockPrefill('');
    const user = userEvent.setup();

    render(<DelinquentRegisterCheckPanel applicationId="app-1" />);
    await waitFor(() => expect(apiFetch).toHaveBeenCalled());
    await user.type(screen.getByPlaceholderText('Candidate ID number'), '8001015800088');
    apiFetch.mockResolvedValueOnce(response(200, { matched: false, idNumber: '8001015800088' }));
    await user.click(screen.getByRole('button', { name: /check/i }));

    await waitFor(() =>
      expect(apiFetch).toHaveBeenCalledWith('/api/delinquent-register/check', expect.objectContaining({
        method: 'POST',
        body: JSON.stringify({ idNumber: '8001015800088', applicationId: 'app-1' }),
      })),
    );
  });

  it('reports a clear result as clear, not as an error', async () => {
    mockPrefill('');
    const user = userEvent.setup();

    render(<DelinquentRegisterCheckPanel applicationId="app-1" />);
    await waitFor(() => expect(apiFetch).toHaveBeenCalled());
    await user.type(screen.getByPlaceholderText('Candidate ID number'), '8001015800088');
    apiFetch.mockResolvedValueOnce(response(200, { matched: false, idNumber: '8001015800088' }));
    await user.click(screen.getByRole('button', { name: /check/i }));

    expect(await screen.findByText(/clear/i)).toBeInTheDocument();
  });

  // The concrete near-miss this feature exists to prevent: a reviewer resolving a match must
  // never be handed the CV, only the ID document.
  it('on a match, shows only the ID document link — never a CV', async () => {
    mockPrefill('');
    const user = userEvent.setup();

    render(<DelinquentRegisterCheckPanel applicationId="app-1" />);
    await waitFor(() => expect(apiFetch).toHaveBeenCalled());
    await user.type(screen.getByPlaceholderText('Candidate ID number'), '8001015800088');
    apiFetch.mockResolvedValueOnce(response(200, {
      matched: true,
      idNumber: '8001015800088',
      matchedName: 'Jane Doe',
      matchedCategory: 'Fraud',
      matchedReason: 'Invoiced twice for the same work',
      idDocument: { id: 'doc-id', filename: 'id-copy.pdf', url: 'https://files.example.com/id-copy.pdf' },
    }));
    await user.click(screen.getByRole('button', { name: /check/i }));

    expect(await screen.findByText('Match found')).toBeInTheDocument();
    expect(screen.getByText('Jane Doe')).toBeInTheDocument();
    const link = screen.getByRole('link', { name: /view id document/i });
    expect(link).toHaveAttribute('href', 'https://files.example.com/id-copy.pdf');
    expect(screen.queryByText(/cv/i)).not.toBeInTheDocument();
  });

  it('carries a failure as an error rather than a silent clear', async () => {
    mockPrefill('');
    const user = userEvent.setup();

    render(<DelinquentRegisterCheckPanel applicationId="app-1" />);
    await waitFor(() => expect(apiFetch).toHaveBeenCalled());
    await user.type(screen.getByPlaceholderText('Candidate ID number'), '8001015800088');
    apiFetch.mockResolvedValueOnce(response(500, {}));
    await user.click(screen.getByRole('button', { name: /check/i }));

    expect(await screen.findByText(/could not run/i)).toBeInTheDocument();
    expect(screen.queryByText(/clear/i)).not.toBeInTheDocument();
  });
});
