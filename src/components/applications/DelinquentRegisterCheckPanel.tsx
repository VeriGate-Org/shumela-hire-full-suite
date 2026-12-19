'use client';

import React, { useState } from 'react';
import { delinquentRegisterService, DelinquentRegisterCheckResult } from '@/services/delinquentRegisterService';

interface DelinquentRegisterCheckPanelProps {
  applicationId: number | string;
}

/**
 * Register #17 — checks a candidate against IDC's internal fraud/non-delivery register. The ID
 * number is never shown or typed here: it is resolved server-side from the candidate's own
 * stored profile at the moment the check runs. If nothing is on file, the backend refuses
 * outright and that refusal is what's shown — there is no fallback manual-entry field.
 *
 * <p>On a match, only the matched entry's own details and the candidate's ID document are shown —
 * never the CV or any other attachment. This is the concrete near-miss IDC described: a CV was
 * nearly sent to a delinquent-register reviewer who should only ever see the ID.
 */
export default function DelinquentRegisterCheckPanel({ applicationId }: DelinquentRegisterCheckPanelProps) {
  const [checking, setChecking] = useState(false);
  const [result, setResult] = useState<DelinquentRegisterCheckResult | null>(null);
  const [error, setError] = useState<string | null>(null);

  const handleCheck = async () => {
    setChecking(true);
    setError(null);
    setResult(null);
    try {
      const outcome = await delinquentRegisterService.check(String(applicationId));
      setResult(outcome);
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Could not run the delinquent-register check.');
    } finally {
      setChecking(false);
    }
  };

  return (
    <div className="rounded-control border border-border bg-card p-4">
      <h3 className="text-sm font-bold text-foreground">Delinquent register check</h3>
      <p className="mt-0.5 text-xs text-muted-foreground">
        IDC&apos;s internal fraud / non-delivery register — not a national register.
      </p>

      <button
        onClick={() => void handleCheck()}
        disabled={checking}
        className="mt-3 rounded-control bg-primary px-3 py-1.5 text-sm font-medium text-primary-foreground hover:opacity-90 disabled:opacity-50"
      >
        {checking ? 'Checking…' : 'Run check'}
      </button>

      {error && <p className="mt-2 text-xs text-destructive">{error}</p>}

      {result && !result.matched && (
        <p className="mt-3 text-sm text-emerald-700">Clear — no match on the delinquent register.</p>
      )}

      {result && result.matched && (
        <div className="mt-3 rounded-control border border-red-200 bg-red-50 p-3">
          <p className="text-sm font-semibold text-red-800">Match found</p>
          {result.matchedName && <p className="mt-1 text-sm text-red-700">{result.matchedName}</p>}
          {result.matchedCategory && <p className="text-xs text-red-700">Category: {result.matchedCategory}</p>}
          {result.matchedReason && <p className="text-xs text-red-700">{result.matchedReason}</p>}
          {/* Only the ID document, deliberately — never the CV or any other attachment. */}
          {result.idDocument ? (
            <a
              href={result.idDocument.url}
              target="_blank"
              rel="noopener noreferrer"
              className="mt-2 inline-block text-xs font-medium text-red-800 underline"
            >
              View ID document ({result.idDocument.filename})
            </a>
          ) : (
            <p className="mt-2 text-xs text-red-700">No ID document on file for this application.</p>
          )}
        </div>
      )}
    </div>
  );
}
