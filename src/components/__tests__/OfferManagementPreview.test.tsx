/**
 * The e-sign modal went straight from the candidate-details screen to sendForSignature with no
 * document shown — a recruiter had no way to see what was about to be sent before sending it.
 * These confirm the new "Preview document" button fetches and opens the real merged document, and
 * that it never blocks or changes the existing send flow when skipped.
 */
import React from 'react';
import { render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import OfferManagement from '@/components/OfferManagement';

const mockApiFetch = jest.fn();
const mockToast = jest.fn();

jest.mock('@/lib/api-fetch', () => ({
  apiFetch: (...args: unknown[]) => mockApiFetch(...args),
}));

jest.mock('@/components/Toast', () => ({
  useToast: () => ({ toast: mockToast }),
}));

jest.mock('@/contexts/AuthContext', () => ({
  useAuth: () => ({ user: { id: 'u1', role: 'ADMIN' } }),
}));

jest.mock('@/services/eSignatureService', () => ({
  eSignatureService: {
    getStatus: jest.fn().mockRejectedValue(new Error('not used')),
    getProvider: jest.fn().mockResolvedValue({ provider: 'kofax', simulated: false }),
    sendForSignature: jest.fn().mockResolvedValue({ envelopeId: 'env-1', status: 'sent', offerId: 1 }),
    simulateSign: jest.fn(),
    downloadSignedDocument: jest.fn(),
  },
}));

const mockPreviewOfferDocument = jest.fn();
jest.mock('@/services/contractDocumentService', () => ({
  contractDocumentService: {
    previewOfferDocument: (...args: unknown[]) => mockPreviewOfferDocument(...args),
  },
}));

const SENT_OFFER = {
  id: 1,
  offerNumber: 'OFF-001',
  version: 1,
  status: 'SENT',
  statusDisplayName: 'Sent',
  offerType: 'FULL_TIME_PERMANENT',
  negotiationStatus: 'NOT_STARTED',
  jobTitle: 'Administrator',
  department: 'Group Risk',
  baseSalary: 780000,
  currency: 'ZAR',
  totalCompensation: 780000,
  startDate: '2027-02-01',
  offerExpiryDate: '2027-01-15',
  negotiationRounds: 0,
  application: {
    id: 1,
    applicant: { fullName: 'Thandiwe Khumalo', email: 'thandiwe@example.com' },
    jobPosting: { title: 'Administrator', department: 'Group Risk' },
  },
  createdAt: '2026-12-01T00:00:00Z',
  createdBy: 1,
};

function ok(body: unknown) {
  return Promise.resolve({
    ok: true,
    status: 200,
    json: () => Promise.resolve(body),
    text: () => Promise.resolve(JSON.stringify(body)),
  });
}

function routeHappyPath() {
  mockApiFetch.mockImplementation((path: string) => {
    if (path.startsWith('/api/offers/search')) return ok({ content: [SENT_OFFER], totalPages: 1 });
    if (path.startsWith('/api/offers/dashboard')) return ok({});
    if (path.startsWith('/api/applications/manage/search')) return ok({ content: [] });
    return ok({});
  });
}

beforeEach(() => {
  mockApiFetch.mockReset();
  mockToast.mockReset();
  mockPreviewOfferDocument.mockReset();
  window.history.replaceState({}, '', '/offers');
  (window.URL as unknown as { createObjectURL: jest.Mock }).createObjectURL = jest.fn(() => 'blob:fake-url');
  (window.URL as unknown as { revokeObjectURL: jest.Mock }).revokeObjectURL = jest.fn();
  jest.spyOn(window, 'open').mockImplementation(() => null);
});

async function openESignModal() {
  routeHappyPath();
  render(<OfferManagement />);
  await userEvent.click(await screen.findByRole('button', { name: /^all$/i }));
  await userEvent.click(await screen.findByRole('button', { name: /e-sign/i }));
  return screen.findByRole('heading', { name: /send for e-signature/i });
}

describe('OfferManagement — document preview', () => {
  it('fetches and opens the real offer document before sending', async () => {
    mockPreviewOfferDocument.mockResolvedValue(new Blob(['%PDF-1.4'], { type: 'application/pdf' }));
    await openESignModal();

    await userEvent.click(screen.getByRole('button', { name: /preview document/i }));

    await waitFor(() => expect(window.open).toHaveBeenCalledWith('blob:fake-url', '_blank'));
    expect(mockPreviewOfferDocument).toHaveBeenCalledWith(SENT_OFFER.id);
  });

  it('shows the real failure reason rather than a silent no-op', async () => {
    mockPreviewOfferDocument.mockRejectedValue(new Error('No contract document template exists for offer type CONSULTANT'));
    await openESignModal();
    (window.open as jest.Mock).mockClear();

    await userEvent.click(screen.getByRole('button', { name: /preview document/i }));

    await waitFor(() =>
      expect(mockToast).toHaveBeenCalledWith(
        expect.stringMatching(/no contract document template exists/i),
        'error',
      ),
    );
    expect(window.open).not.toHaveBeenCalled();
  });

  it('send still works unchanged when preview is never clicked', async () => {
    await openESignModal();

    await userEvent.click(screen.getByRole('button', { name: /^send for signature$/i }));

    await waitFor(() =>
      expect(screen.queryByRole('heading', { name: /send for e-signature/i })).not.toBeInTheDocument(),
    );
    expect(mockPreviewOfferDocument).not.toHaveBeenCalled();
  });
});
