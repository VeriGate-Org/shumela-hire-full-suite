/**
 * The "Letter"/"View Letter" buttons on a DRAFT or APPROVED offer never called the backend at
 * all — "Generate Letter" just flipped local state and opened a static sample PDF
 * (/reports/offer-letter-sample.pdf), and "View Letter" was a plain <a href> to that same file.
 * These confirm both now fetch and open the real merged offer document for that offer.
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
    sendForSignature: jest.fn(),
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

const DRAFT_OFFER = {
  id: 1,
  offerNumber: 'OFF-001',
  version: 1,
  status: 'DRAFT',
  statusDisplayName: 'Draft',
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
    if (path.startsWith('/api/offers/search')) return ok({ content: [DRAFT_OFFER], totalPages: 1 });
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

async function openLetterModal() {
  routeHappyPath();
  render(<OfferManagement />);
  await userEvent.click(await screen.findByRole('button', { name: /^all$/i }));
  await userEvent.click(await screen.findByRole('button', { name: /^letter$/i }));
  return screen.findByRole('heading', { name: /generate offer letter/i });
}

describe('OfferManagement — offer letter', () => {
  it('Generate Letter fetches and opens the real offer document, not a static sample', async () => {
    mockPreviewOfferDocument.mockResolvedValue(new Blob(['%PDF-1.4'], { type: 'application/pdf' }));
    await openLetterModal();

    await userEvent.click(screen.getByRole('button', { name: /generate letter/i }));

    await waitFor(() => expect(window.open).toHaveBeenCalledWith('blob:fake-url', '_blank'));
    expect(mockPreviewOfferDocument).toHaveBeenCalledWith(DRAFT_OFFER.id);
  });

  it('View Letter re-fetches the real document after it has been generated', async () => {
    mockPreviewOfferDocument.mockResolvedValue(new Blob(['%PDF-1.4'], { type: 'application/pdf' }));
    await openLetterModal();
    await userEvent.click(screen.getByRole('button', { name: /generate letter/i }));
    await waitFor(() => expect(mockPreviewOfferDocument).toHaveBeenCalledTimes(1));
    (window.open as jest.Mock).mockClear();

    await userEvent.click(await screen.findByRole('button', { name: /^view letter$/i }));

    await waitFor(() => expect(window.open).toHaveBeenCalledWith('blob:fake-url', '_blank'));
    expect(mockPreviewOfferDocument).toHaveBeenCalledTimes(2);
  });

  it('shows the real failure reason instead of silently opening nothing', async () => {
    mockPreviewOfferDocument.mockRejectedValue(new Error('No contract document template exists for offer type CONSULTANT'));
    await openLetterModal();
    (window.open as jest.Mock).mockClear();

    await userEvent.click(screen.getByRole('button', { name: /generate letter/i }));

    await waitFor(() =>
      expect(mockToast).toHaveBeenCalledWith(
        expect.stringMatching(/no contract document template exists/i),
        'error',
      ),
    );
    expect(window.open).not.toHaveBeenCalled();
    // A failed generation must not advance to the "already generated" state.
    expect(screen.queryByRole('button', { name: /^view letter$/i })).not.toBeInTheDocument();
  });
});
