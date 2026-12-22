'use client';

import { useState, useEffect } from 'react';
import { apiFetch } from '@/lib/api-fetch';

export interface TeamMember {
  id: string;
  name: string;
  email: string;
  /** As shown to people, for example "HR Administrator". */
  role: string;
}

/** Everyone who can be added to a requisition's team: staff in any role except Employee. */
export function useTeamCandidates() {
  const [people, setPeople] = useState<TeamMember[]>([]);
  const [loading, setLoading] = useState(true);
  const [failed, setFailed] = useState(false);

  useEffect(() => {
    let cancelled = false;
    (async () => {
      try {
        const response = await apiFetch('/api/requisitions/team-candidates');
        const rows = response.ok ? await response.json() : null;
        if (cancelled) return;
        if (Array.isArray(rows)) setPeople(rows);
        else setFailed(true);
      } catch {
        if (!cancelled) setFailed(true);
      } finally {
        if (!cancelled) setLoading(false);
      }
    })();
    return () => { cancelled = true; };
  }, []);

  return { people, loading, failed };
}
