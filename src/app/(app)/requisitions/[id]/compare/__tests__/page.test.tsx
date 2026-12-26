import React from 'react';
import { render, screen, waitFor, fireEvent } from '@testing-library/react';
import CandidateComparisonClientPage from '../ClientPage';
import { CandidateComparisonResponse } from '@/types/candidateComparison';

/**
 * Register #115: no view anywhere compared candidates interviewed for a requisition, and no
 * preferred-candidate mechanism existed — grounded in the real IDC "TA Integrated Matrix"
 * template's "Totals" sheet (weighted Overall Score, band-dependent weights, EE block, 4-tier
 * recommendation band).
 */

const mockPush = jest.fn();
let currentPath = '/requisitions/req-1/compare';
jest.mock('next/navigation', () => ({
  usePathname: () => currentPath,
  useRouter: () => ({ push: mockPush }),
}));

const pageHeading = new Proxy({} as Record<string, jest.Mock>, {
  get: (target, key: string) => (target[key] ??= jest.fn()),
});
jest.mock('@/contexts/PageHeadingContext', () => ({
  usePageHeading: () => pageHeading,
}));

jest.mock('@/contexts/AuthContext', () => ({
  useAuth: () => ({ user: { id: 'user-1', role: 'ADMIN' } }),
}));

const mockToast = jest.fn();
jest.mock('@/components/Toast', () => ({
  useToast: () => ({ toast: mockToast }),
}));

const mockDownloadComparisonPdf = jest.fn().mockResolvedValue(undefined);
jest.mock('@/services/candidateComparisonReportService', () => ({
  candidateComparisonReportService: {
    downloadComparisonPdf: (...args: unknown[]) => mockDownloadComparisonPdf(...args),
  },
}));

const mockApiFetch = jest.fn();
jest.mock('@/lib/api-fetch', () => ({
  apiFetch: (...args: unknown[]) => mockApiFetch(...args),
  refusalMessage: async () => 'refused',
}));

function ok(body: unknown) {
  return Promise.resolve({ ok: true, status: 200, json: () => Promise.resolve(body) });
}

const COMPARISON: CandidateComparisonResponse = {
  requisitionId: 'req-1',
  jobTitle: 'Investment Analyst',
  band: 'STANDARD',
  qualificationsWeight: 0.10,
  experienceWeight: 0.25,
  assessmentsWeight: 0.20,
  interviewWeight: 0.45,
  bandWeightingDefaulted: false,
  preferredApplicationId: null,
  preferredCandidateJustification: null,
  preferredCandidateMarkedBy: null,
  preferredCandidateMarkedAt: null,
  candidates: [
    {
      applicationId: 'app-1',
      candidateName: 'Thandiwe Candidate',
      gender: 'Female',
      race: 'African',
      disabilityStatus: null,
      qualifications: { rawValue: 80, rawScale: '0-100', weight: 0.10, available: true, unavailableReason: null },
      experience: { rawValue: 60, rawScale: '0-100', weight: 0.25, available: true, unavailableReason: null },
      assessments: { rawValue: null, rawScale: '1-5', weight: 0.20, available: false, unavailableReason: 'no completed, scored psychometric assessment on file yet' },
      interview: { rawValue: 4, rawScale: '1-5', weight: 0.45, available: true, unavailableReason: null },
      // qualifications 0.80*0.10 + experience 0.60*0.25 + interview 0.80*0.45 = 0.59, over a live
      // weight of 0.80 (assessments excluded) = 73.75%.
      overallScorePercent: 73.75,
      recommendationBand: 'RECOMMENDED',
      scoredWeightFraction: 0.80,
      preferred: false,
    },
  ],
};

function stubLoad(overrides?: Partial<typeof COMPARISON>) {
  mockApiFetch.mockImplementation((url: string, init?: RequestInit) => {
    if (url === '/api/requisitions/req-1/candidate-comparison' && (!init || init.method === undefined)) {
      return ok({ ...COMPARISON, ...overrides });
    }
    return ok({});
  });
}

beforeEach(() => {
  mockApiFetch.mockReset();
  mockPush.mockReset();
  mockToast.mockReset();
  mockDownloadComparisonPdf.mockReset().mockResolvedValue(undefined);
  currentPath = '/requisitions/req-1/compare';
  stubLoad();
});

describe('candidate comparison page', () => {
  it('shows the weighted scores, Overall Score, and recommendation for each interviewed candidate', async () => {
    render(<CandidateComparisonClientPage />);

    await screen.findByText('Thandiwe Candidate');
    expect(screen.getByText(/Investment Analyst/)).toBeInTheDocument();
    expect(screen.getByText('74%')).toBeInTheDocument();
    expect(screen.getByText('Recommended')).toBeInTheDocument();
    expect(screen.getByText(/based on 80% of the model/)).toBeInTheDocument();
  });

  it('shows an empty state when no candidates have been interviewed yet', async () => {
    stubLoad({ candidates: [] });
    render(<CandidateComparisonClientPage />);

    await screen.findByText(/No candidates have been interviewed/);
  });

  it('warns when band weighting defaulted because the occupational level is unset', async () => {
    stubLoad({ bandWeightingDefaulted: true });
    render(<CandidateComparisonClientPage />);

    await screen.findByText(/category weighting defaulted to the Standard band/);
  });

  it('marks a candidate as preferred and refetches the comparison', async () => {
    mockApiFetch.mockImplementation((url: string, init?: RequestInit) => {
      if (url === '/api/requisitions/req-1/candidate-comparison' && (!init || init.method === undefined)) {
        return ok(COMPARISON);
      }
      if (url === '/api/requisitions/req-1/candidate-comparison/preferred-candidate' && init?.method === 'POST') {
        return ok({});
      }
      return ok({});
    });

    render(<CandidateComparisonClientPage />);
    await screen.findByText('Thandiwe Candidate');

    fireEvent.click(screen.getByText('Mark as preferred'));
    fireEvent.change(screen.getByLabelText(/Why is this the preferred candidate/), {
      target: { value: 'Strongest technical interview' },
    });
    fireEvent.click(screen.getByText('Confirm'));

    await waitFor(() => expect(mockApiFetch).toHaveBeenCalledWith(
      '/api/requisitions/req-1/candidate-comparison/preferred-candidate',
      expect.objectContaining({
        method: 'POST',
        body: JSON.stringify({ applicationId: 'app-1', justification: 'Strongest technical interview' }),
      }),
    ));
    await waitFor(() => expect(mockToast).toHaveBeenCalledWith(
      expect.stringContaining('marked as preferred'), 'success',
    ));
  });

  it('shows the preferred-candidate banner and clears the decision', async () => {
    stubLoad({
      preferredApplicationId: 'app-1',
      preferredCandidateJustification: 'Strongest technical interview',
      preferredCandidateMarkedBy: 'Jane HR',
      candidates: [{ ...COMPARISON.candidates[0], preferred: true }],
    });
    mockApiFetch.mockImplementation((url: string, init?: RequestInit) => {
      if (url === '/api/requisitions/req-1/candidate-comparison' && (!init || init.method === undefined)) {
        return ok({
          ...COMPARISON,
          preferredApplicationId: 'app-1',
          preferredCandidateJustification: 'Strongest technical interview',
          preferredCandidateMarkedBy: 'Jane HR',
          candidates: [{ ...COMPARISON.candidates[0], preferred: true }],
        });
      }
      if (url === '/api/requisitions/req-1/candidate-comparison/preferred-candidate' && init?.method === 'DELETE') {
        return ok({});
      }
      return ok({});
    });

    render(<CandidateComparisonClientPage />);
    await screen.findByText(/is marked as the preferred candidate/);
    expect(screen.getByText('Strongest technical interview')).toBeInTheDocument();

    fireEvent.click(screen.getByText('Clear decision'));

    await waitFor(() => expect(mockApiFetch).toHaveBeenCalledWith(
      '/api/requisitions/req-1/candidate-comparison/preferred-candidate',
      expect.objectContaining({ method: 'DELETE' }),
    ));
  });

  it('register #124 (planned): "Download PDF" downloads this requisition\'s comparison', async () => {
    render(<CandidateComparisonClientPage />);

    const downloadButton = await screen.findByText('Download PDF');
    fireEvent.click(downloadButton);

    expect(mockDownloadComparisonPdf).toHaveBeenCalledWith('req-1');
  });

  it('register #124 (planned): shows "Generating…" while the download is in flight', async () => {
    let resolveDownload: () => void = () => {};
    mockDownloadComparisonPdf.mockReturnValueOnce(new Promise<void>((resolve) => { resolveDownload = resolve; }));
    render(<CandidateComparisonClientPage />);

    const downloadButton = await screen.findByText('Download PDF');
    fireEvent.click(downloadButton);

    await screen.findByText('Generating…');
    resolveDownload();
    await screen.findByText('Download PDF');
  });

  it('register #124 (planned): toasts an error if the download fails', async () => {
    mockDownloadComparisonPdf.mockRejectedValueOnce(new Error('Failed to download candidate comparison PDF'));
    render(<CandidateComparisonClientPage />);

    const downloadButton = await screen.findByText('Download PDF');
    fireEvent.click(downloadButton);

    await waitFor(() => expect(mockToast).toHaveBeenCalledWith('Failed to download candidate comparison PDF', 'error'));
  });
});
