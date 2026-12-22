'use client';

import React, { useCallback, useEffect, useState } from 'react';
import { apiFetch } from '@/lib/api-fetch';
import VerificationStatusSummary, { VerificationSummary } from '@/components/VerificationStatusSummary';
import DelinquentRegisterCheckPanel from './DelinquentRegisterCheckPanel';

interface BackgroundChecksPanelProps {
  applicationId: string;
  candidateName?: string;
  candidateEmail?: string;
  readOnly?: boolean;
}

/** The pipeline's background-check controls for one candidate, for somebody without the pipeline. */
export default function BackgroundChecksPanel({
  applicationId,
  candidateName,
  candidateEmail,
  readOnly = false,
}: BackgroundChecksPanelProps) {
  const [summary, setSummary] = useState<VerificationSummary | null>(null);
  const [state, setState] = useState<'loading' | 'ready' | 'failed'>('loading');

  const load = useCallback(async () => {
    try {
      const response = await apiFetch(`/api/background-checks/summary?applicationIds=${applicationId}`);
      if (!response.ok) throw new Error();
      const data = await response.json();
      setSummary(data?.[applicationId] ?? null);
      setState('ready');
    } catch {
      setState('failed');
    }
  }, [applicationId]);

  useEffect(() => {
    void load();
  }, [load]);

  return (
    <section aria-label="Background checks" className="space-y-4">
      <h3 className="text-sm font-semibold text-foreground">Background checks</h3>
      {state === 'failed' ? (
        <p className="text-sm text-muted-foreground">Background checks could not be loaded. Refresh to try again.</p>
      ) : summary ? (
        <VerificationStatusSummary
          summary={summary}
          candidateName={candidateName}
          candidateEmail={candidateEmail}
          onChecksUpdated={load}
          readOnly={readOnly}
        />
      ) : (
        <p className="text-sm text-muted-foreground">
          {state === 'loading' ? 'Loading…' : 'No background checks are set up for this vacancy.'}
        </p>
      )}
      {!readOnly && <DelinquentRegisterCheckPanel applicationId={applicationId} />}
    </section>
  );
}
