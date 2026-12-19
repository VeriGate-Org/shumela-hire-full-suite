'use client';

import React, { useEffect, useState } from 'react';
import { delinquentRegisterService, DelinquentRegisterCheckResult } from '@/services/delinquentRegisterService';

interface DelinquentRegisterCheckPanelProps {
  applicationId: number | string;
}

/**
 * Register #17 — checks a candidate's ID number against IDC's internal fraud/non-delivery
 * register. Pre-fills from {@code Applicant.idPassportNumber}, already captured at profile time,
 * so the reviewer does not have to retype it — still editable, since it is the reviewer's call
 * whether to trust what is on file.
 *
 * <p>On a match, only the matched entry's own details and the candidate's ID document are shown —
 * never the CV or any other attachment. This is the concrete near-miss IDC described: a CV was
 * nearly sent to a delinquent-register reviewer who should only ever see the ID.
 */
export default function DelinquentRegisterCheckPanel({ applicationId }: DelinquentRegisterCheckPanelProps) {
  const [idNumber, setIdNumber] = useState('');
  const [checking, setChecking] = useState(false);
  const [result, setResult] = useState<DelinquentRegisterCheckResult | null>(null);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    let cancelled = false;
    delinquentRegisterService.getApplicantIdNumber(String(applicationId)).then((stored) => {
      // Guard against a slow fetch landing after the reviewer has already started typing —
      // their input wins, the pre-fill never overwrites it.
      if (!cancelled && stored) {
        setIdNumber((current) => (current ? current : stored));
      }
    });
    return () => {
      cancelled = true;
    };
  }, [applicationId]);

  const handleCheck = async () => {
    if (!idNumber.trim()) return;
    setChecking(true);
    setError(null);
    setResult(null);
    try {
      const outcome = await delinquentRegisterService.check(idNumber.trim(), String(applicationId));
      setResult(outcome);
    } catch {
      setError('Could not run the delinquent-register check.');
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

      <div className="mt-3 flex gap-2">
        <input
          type="text"
          value={idNumber}
          onChange={(e) => setIdNumber(e.target.value)}
          placeholder="Candidate ID number"
          className="flex-1 rounded-control border border-border px-3 py-1.5 text-sm"
        />
        <button
          onClick={() => void handleCheck()}
          disabled={checking || !idNumber.trim()}
          className="rounded-control bg-primary px-3 py-1.5 text-sm font-medium text-primary-foreground hover:opacity-90 disabled:opacity-50"
        >
          {checking ? 'Checking…' : 'Check'}
        </button>
      </div>
      <p className="mt-1 text-[0.6875rem] text-muted-foreground">
        Pre-filled from the candidate&apos;s profile when on file — editable before checking.
      </p>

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
