import React from 'react';
import { render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import DelinquentRegisterCheckPanel from '../DelinquentRegisterCheckPanel';

const apiFetch = jest.fn();
jest.mock('@/lib/api-fetch', () => ({
  apiFetch: (...args: unknown[]) => apiFetch(...args),
  refusalMessage: async (response: { json: () => Promise<{ message?: string; error?: string }> }) => {
    const body: { message?: string; error?: string } = await response.json().catch(() => ({}));
    return body.message ?? body.error ?? 'HTTP error';
  },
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

  it('has no ID number field anywhere — not shown, not typed', () => {
    render(<DelinquentRegisterCheckPanel applicationId="app-1" />);

    expect(screen.queryByPlaceholderText(/id number/i)).not.toBeInTheDocument();
    expect(screen.queryByRole('textbox')).not.toBeInTheDocument();
  });

  it('runs the check against this application with no ID number in the request', async () => {
    apiFetch.mockResolvedValue(response(200, { matched: false, idNumber: '8001015800088' }));
    const user = userEvent.setup();

    render(<DelinquentRegisterCheckPanel applicationId="app-1" />);
    await user.click(screen.getByRole('button', { name: /run check/i }));

    expect(apiFetch).toHaveBeenCalledWith('/api/delinquent-register/check', expect.objectContaining({
      method: 'POST',
      body: JSON.stringify({ applicationId: 'app-1' }),
    }));
  });

  it('reports a clear result as clear, not as an error', async () => {
    apiFetch.mockResolvedValue(response(200, { matched: false, idNumber: '8001015800088' }));
    const user = userEvent.setup();

    render(<DelinquentRegisterCheckPanel applicationId="app-1" />);
    await user.click(screen.getByRole('button', { name: /run check/i }));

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
    await user.click(screen.getByRole('button', { name: /run check/i }));

    expect(await screen.findByText('Match found')).toBeInTheDocument();
    expect(screen.getByText('Jane Doe')).toBeInTheDocument();
    const link = screen.getByRole('link', { name: /view id document/i });
    expect(link).toHaveAttribute('href', 'https://files.example.com/id-copy.pdf');
    expect(screen.queryByText(/cv/i)).not.toBeInTheDocument();
  });

  // The backend blocks outright when the candidate has no ID number on file — no fallback field,
  // this refusal message is the entire UI response.
  it('surfaces a block with no ID number on file as the refusal message, not a generic error', async () => {
    apiFetch.mockResolvedValue(response(400, {
      error: 'No ID number on file for this candidate — ask them to update their profile before a check can be run.',
    }));
    const user = userEvent.setup();

    render(<DelinquentRegisterCheckPanel applicationId="app-1" />);
    await user.click(screen.getByRole('button', { name: /run check/i }));

    expect(await screen.findByText(/no id number on file/i)).toBeInTheDocument();
  });

  it('carries any other failure as an error rather than a silent clear', async () => {
    apiFetch.mockResolvedValue(response(500, {}));
    const user = userEvent.setup();

    render(<DelinquentRegisterCheckPanel applicationId="app-1" />);
    await user.click(screen.getByRole('button', { name: /run check/i }));

    expect(await screen.findByText(/http error/i)).toBeInTheDocument();
    expect(screen.queryByText(/clear/i)).not.toBeInTheDocument();
  });
});
