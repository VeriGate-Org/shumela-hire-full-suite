'use client';

import { useCallback, useEffect, useState } from 'react';
import { useAuth } from '@/contexts/AuthContext';

export interface OwnWork {
  /** False until the address has been read. Load nothing before then. */
  ready: boolean;
  /** Whether this role has the filter at all. */
  available: boolean;
  /** Whether only this person's own work is shown. */
  mine: boolean;
  setMine: (mine: boolean) => void;
}

/** Links that name one record must find it, whoever's vacancy it is on. */
const NAMES_A_RECORD = ['search', 'feedback'];

/**
 * The "Your vacancies" filter: on when a Recruiter opens the page, and removable.
 *
 * <p>It starts off when the link says so (`?everyone=1`, which the dashboard sends once its own
 * filter has been removed) or names a particular record. What counts as theirs is decided by the
 * server, in `OwnWork.java`. It narrows the view; it does not restrict access.
 */
export function useOwnWork(): OwnWork {
  const { user } = useAuth();
  const available = user?.role === 'RECRUITER';
  const [ready, setReady] = useState(false);
  const [on, setOn] = useState(true);

  useEffect(() => {
    // In an effect, not the initial state: these pages are exported statically, where reading
    // `window` while rendering would not match the prerendered page.
    const params = new URLSearchParams(window.location.search);
    if (params.get('everyone') === '1' || NAMES_A_RECORD.some((name) => params.get(name))) setOn(false);
    setReady(true);
  }, []);

  const setMine = useCallback((mine: boolean) => setOn(mine), []);
  return { ready, available, mine: available && on, setMine };
}

/** Adds the filter to an API path. */
export function withOwnWork(path: string, mine: boolean): string {
  return mine ? `${path}${path.includes('?') ? '&' : '?'}mine=true` : path;
}
