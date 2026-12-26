'use client';

import React from 'react';
import Link from 'next/link';

interface PreferredCandidateBannerProps {
  candidateName: string;
  justification: string | null;
  markedBy: string | null;
  markedAt: string | null;
  onClear: () => void;
  clearing: boolean;
  /** Link to the full comparison screen — omit on the comparison screen itself. */
  compareHref?: string;
}

/**
 * Shared between the candidate comparison screen and the requisition's own detail page —
 * register #115's decision had nowhere to be seen except the comparison sub-screen; this is the
 * same banner rendered on both, not a near-duplicate that can drift.
 */
export default function PreferredCandidateBanner({
  candidateName,
  justification,
  markedBy,
  markedAt,
  onClear,
  clearing,
  compareHref,
}: PreferredCandidateBannerProps) {
  return (
    <div className="enterprise-card bg-success-bg border border-success text-success-on-tint text-sm px-4 py-3 mb-4 flex items-start justify-between gap-4">
      <div>
        <p className="font-semibold">{candidateName} is marked as the preferred candidate</p>
        {justification && <p className="mt-1">{justification}</p>}
        {markedBy && (
          <p className="mt-1 opacity-80">
            Marked by {markedBy}
            {markedAt ? ` on ${new Date(markedAt).toLocaleDateString()}` : ''}
          </p>
        )}
        {compareHref && (
          <Link href={compareHref} className="mt-1.5 inline-block text-sm font-medium underline">
            View comparison
          </Link>
        )}
      </div>
      <button
        type="button"
        onClick={onClear}
        disabled={clearing}
        className="text-sm font-medium underline shrink-0 disabled:opacity-50"
      >
        {clearing ? 'Clearing…' : 'Clear decision'}
      </button>
    </div>
  );
}
