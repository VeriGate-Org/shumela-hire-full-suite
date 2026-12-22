'use client';

import React from 'react';
import { XMarkIcon } from '@heroicons/react/24/outline';
import type { OwnWork } from '@/hooks/useOwnWork';

/** The removable "Your vacancies" filter. Draws nothing for roles that do not have it. */
export default function OwnWorkFilter({ own, shows }: { own: OwnWork; /** "applications" */ shows: string }) {
  if (!own.available) return null;
  return (
    <div role="group" aria-label="Whose work is shown" className="flex flex-wrap items-center gap-3 text-xs text-muted-foreground">
      {own.mine ? (
        <>
          <button
            type="button"
            onClick={() => own.setMine(false)}
            aria-label="Remove filter: Your vacancies"
            className="inline-flex items-center gap-1.5 rounded-full bg-primary px-3.5 py-1.5 font-bold text-white hover:bg-primary/90"
          >
            Your vacancies
            <XMarkIcon className="h-3.5 w-3.5" aria-hidden="true" />
          </button>
          <span>Showing {shows} on vacancies you raised or are assigned to.</span>
        </>
      ) : (
        <>
          <span>Showing everyone&apos;s {shows}.</span>
          <button type="button" onClick={() => own.setMine(true)} className="font-semibold text-primary hover:underline">
            Show only your vacancies
          </button>
        </>
      )}
    </div>
  );
}
