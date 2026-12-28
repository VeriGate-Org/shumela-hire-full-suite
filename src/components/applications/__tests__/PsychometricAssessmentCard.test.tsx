import React from 'react';
import { render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import PsychometricAssessmentCard from '../PsychometricAssessmentCard';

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

function mockApi(consents: unknown[], assessments: unknown[]) {
  apiFetch.mockImplementation((url: string) => {
    if (url.includes('/consent-requests')) return Promise.resolve(response(200, consents));
    if (url.includes('/psychometric-assessments')) return Promise.resolve(response(200, assessments));
    return Promise.resolve(response(200, {}));
  });
}

describe('PsychometricAssessmentCard', () => {
  beforeEach(() => {
    apiFetch.mockReset();
  });

  it('offers to request an assessment when none exists yet', async () => {
    mockApi([], []);

    render(<PsychometricAssessmentCard applicationId="app-1" />);

    expect(await screen.findByRole('button', { name: /request assessment/i })).toBeInTheDocument();
    expect(screen.getAllByText('Not requested')).toHaveLength(2);
  });

  it('inks its outline action buttons for sitting on the transparent surface, not the gold fill', async () => {
    // "Request Assessment" was unreadable: the button has bg-transparent at rest, but used
    // text-cta-foreground — the ink for sitting ON the gold fill, correct only once hover:bg-cta
    // actually applies it. text-cta-on-surface is the token for the un-filled state.
    mockApi([], []);

    render(<PsychometricAssessmentCard applicationId="app-1" />);

    const button = await screen.findByRole('button', { name: /request assessment/i });

    expect(button.className).toContain('text-cta-on-surface');
    expect(button.className).not.toMatch(/(?<!hover:)text-cta-foreground/);
  });

  it('requesting an assessment links it to the latest psychometric consent request, if any', async () => {
    mockApi(
      [{ id: 'consent-1', consentType: 'PSYCHOMETRIC_ASSESSMENT', status: 'SENT' }],
      [],
    );
    apiFetch.mockImplementation((url: string, init?: RequestInit) => {
      if (url === '/api/psychometric-assessments' && init?.method === 'POST') {
        return Promise.resolve(response(200, { id: 'assess-1', status: 'PENDING_CONSENT' }));
      }
      if (url.includes('/consent-requests')) {
        return Promise.resolve(response(200, [{ id: 'consent-1', consentType: 'PSYCHOMETRIC_ASSESSMENT', status: 'SENT' }]));
      }
      if (url.includes('/psychometric-assessments')) return Promise.resolve(response(200, []));
      return Promise.resolve(response(200, {}));
    });
    const user = userEvent.setup();

    render(<PsychometricAssessmentCard applicationId="app-1" />);
    await user.click(await screen.findByRole('button', { name: /request assessment/i }));

    expect(apiFetch).toHaveBeenCalledWith('/api/psychometric-assessments', expect.objectContaining({
      method: 'POST',
      body: JSON.stringify({ applicationId: 'app-1', consentRequestId: 'consent-1' }),
    }));
  });

  it('links through to the application page to manage consent, rather than offering to schedule, while unsigned', async () => {
    mockApi(
      [{ id: 'consent-1', consentType: 'PSYCHOMETRIC_ASSESSMENT', status: 'SENT' }],
      [{ id: 'assess-1', status: 'PENDING_CONSENT' }],
    );

    render(<PsychometricAssessmentCard applicationId="app-1" />);

    const link = await screen.findByRole('link', { name: /manage consent/i });
    expect(link).toHaveAttribute('href', '/applications/app-1');
    expect(screen.queryByRole('button', { name: /^schedule$/i })).not.toBeInTheDocument();
  });

  it('offers to schedule once the linked consent is signed', async () => {
    mockApi(
      [{ id: 'consent-1', consentType: 'PSYCHOMETRIC_ASSESSMENT', status: 'SIGNED' }],
      [{ id: 'assess-1', status: 'PENDING_CONSENT' }],
    );

    render(<PsychometricAssessmentCard applicationId="app-1" />);

    expect(await screen.findByRole('button', { name: /^schedule$/i })).toBeInTheDocument();
    expect(screen.queryByRole('link', { name: /manage consent/i })).not.toBeInTheDocument();
  });

  it('offers to start a scheduled assessment', async () => {
    mockApi([], [{ id: 'assess-1', status: 'SCHEDULED', scheduledAt: '2026-12-22T10:00:00' }]);

    render(<PsychometricAssessmentCard applicationId="app-1" />);

    expect(await screen.findByRole('button', { name: /start assessment/i })).toBeInTheDocument();
    expect(screen.getByText(/scheduled — 22 dec/i)).toBeInTheDocument();
  });

  it('offers to complete an in-progress assessment with a report file and a recommendation', async () => {
    mockApi([], [{ id: 'assess-1', status: 'IN_PROGRESS' }]);

    render(<PsychometricAssessmentCard applicationId="app-1" />);

    expect(await screen.findByRole('button', { name: /complete assessment/i })).toBeInTheDocument();
    expect(screen.getByPlaceholderText(/recommendation/i)).toBeInTheDocument();
  });

  it('shows a completed assessment as filed with no further action offered', async () => {
    mockApi([], [{ id: 'assess-1', status: 'COMPLETED' }]);

    render(<PsychometricAssessmentCard applicationId="app-1" />);

    expect(await screen.findByText('Filed')).toBeInTheDocument();
    expect(screen.queryByRole('button')).not.toBeInTheDocument();
  });

  it('never offers any action when read-only', async () => {
    mockApi([], [{ id: 'assess-1', status: 'SCHEDULED', scheduledAt: '2026-12-22T10:00:00' }]);

    render(<PsychometricAssessmentCard applicationId="app-1" readOnly />);

    await screen.findByText(/scheduled — 22 dec/i);
    expect(screen.queryByRole('button')).not.toBeInTheDocument();
    expect(screen.queryByRole('link')).not.toBeInTheDocument();
  });
});
