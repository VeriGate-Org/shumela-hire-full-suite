'use client';

import React, { useState, useEffect, useCallback } from 'react';
import { consentRequestService, ConsentRequest } from '@/services/consentRequestService';
import { CheckCircleIcon, ExclamationTriangleIcon } from '@heroicons/react/24/outline';

const CONSENT_TYPE_LABELS: Record<string, string> = {
  IDC_RECRUITMENT: 'IDC Recruitment Consent',
  PSYCHOMETRIC_ASSESSMENT: 'Psychometric Assessment Consent',
  DOTS_BACKGROUND_CHECK: 'DOTS Background Check Consent',
};

/**
 * Staff follow-up list for consent requests flagged "handle manually" (e.g. an institution
 * that requires a wet signature) — these never go through e-signature, so they need someone
 * to tick them off by hand once the paperwork actually comes back. Register item #57.
 */
export default function PendingManualConsentList() {
  const [requests, setRequests] = useState<ConsentRequest[]>([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const [actionLoading, setActionLoading] = useState<string | null>(null);

  const load = useCallback(async () => {
    setLoading(true);
    setError(null);
    try {
      setRequests(await consentRequestService.getPendingManualCompletions());
    } catch (err: any) {
      setError(err.message || 'Failed to load pending manual completions');
    } finally {
      setLoading(false);
    }
  }, []);

  useEffect(() => {
    load();
  }, [load]);

  const handleMarkCompleted = async (id: string) => {
    setActionLoading(id);
    setError(null);
    try {
      await consentRequestService.recordManualCompletion(id);
      await load();
    } catch (err: any) {
      setError(err.message || 'Failed to record manual completion');
    } finally {
      setActionLoading(null);
    }
  };

  if (loading) {
    return <p className="text-sm text-muted-foreground">Loading...</p>;
  }

  return (
    <div className="bg-card dark:bg-card rounded-lg shadow overflow-hidden">
      {error && (
        <div className="px-6 py-3 bg-red-50 border-b border-red-200 text-red-700 text-sm">{error}</div>
      )}
      {requests.length === 0 ? (
        <div className="text-center py-12 text-muted-foreground">
          <CheckCircleIcon className="h-12 w-12 mx-auto mb-4 opacity-50" />
          <p>Nothing awaiting manual completion</p>
        </div>
      ) : (
        <table className="min-w-full divide-y divide-gray-200 dark:divide-gray-700">
          <thead className="bg-muted dark:bg-background">
            <tr>
              <th className="px-6 py-3 text-left text-xs font-medium text-muted-foreground uppercase">Candidate</th>
              <th className="px-6 py-3 text-left text-xs font-medium text-muted-foreground uppercase">Type</th>
              <th className="px-6 py-3 text-left text-xs font-medium text-muted-foreground uppercase">Reason</th>
              <th className="px-6 py-3 text-left text-xs font-medium text-muted-foreground uppercase">Requested</th>
              <th className="px-6 py-3" />
            </tr>
          </thead>
          <tbody className="divide-y divide-gray-200 dark:divide-gray-700">
            {requests.map((request) => (
              <tr key={request.id} className="hover:bg-muted dark:hover:bg-muted">
                <td className="px-6 py-4 text-sm text-foreground dark:text-white">{request.candidateName || '-'}</td>
                <td className="px-6 py-4 text-sm text-muted-foreground">{CONSENT_TYPE_LABELS[request.consentType] || request.consentType}</td>
                <td className="px-6 py-4 text-sm text-muted-foreground max-w-xs">
                  <span className="flex items-center gap-1.5">
                    <ExclamationTriangleIcon className="h-4 w-4 text-amber-500 shrink-0" />
                    {request.manualHandlingReason || '-'}
                  </span>
                </td>
                <td className="px-6 py-4 text-sm text-muted-foreground">
                  {request.requestedAt ? new Date(request.requestedAt).toLocaleDateString() : '-'}
                </td>
                <td className="px-6 py-4 text-right">
                  <button
                    onClick={() => handleMarkCompleted(request.id)}
                    disabled={actionLoading !== null}
                    className="inline-flex items-center gap-1.5 px-3 py-1.5 bg-cta text-cta-foreground text-xs font-medium rounded-full hover:opacity-90 disabled:opacity-50 transition-opacity"
                  >
                    {actionLoading === request.id ? 'Saving...' : 'Mark Completed'}
                  </button>
                </td>
              </tr>
            ))}
          </tbody>
        </table>
      )}
    </div>
  );
}
