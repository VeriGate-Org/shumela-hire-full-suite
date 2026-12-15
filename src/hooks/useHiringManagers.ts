'use client';

import { useState, useEffect } from 'react';
import { apiFetch } from '@/lib/api-fetch';

export interface HiringManagerOption {
  id: string;
  name: string;
  email: string;
}

interface InterviewerRow {
  id: string | number;
  name: string;
  email: string;
  role: string;
}

/**
 * GET /api/auth/interviewers answers for four roles at once (INTERVIEWER, HR_MANAGER, RECRUITER,
 * HIRING_MANAGER); this is the one call site that only wants the fourth. "Hiring Manager" is
 * User.Role.HIRING_MANAGER.getDisplayName() — pure, so it can be pinned by a test without a fetch
 * mock.
 */
export function filterHiringManagers(rows: InterviewerRow[]): HiringManagerOption[] {
  return rows
    .filter((r) => r.role === 'Hiring Manager')
    .map((r) => ({ id: String(r.id), name: r.name, email: r.email }));
}

export function useHiringManagers() {
  const [hiringManagers, setHiringManagers] = useState<HiringManagerOption[]>([]);
  const [loading, setLoading] = useState(true);

  useEffect(() => {
    let cancelled = false;
    const load = async () => {
      try {
        const response = await apiFetch('/api/auth/interviewers');
        if (response.ok) {
          const rows = await response.json();
          if (!cancelled) setHiringManagers(filterHiringManagers(rows));
        } else if (!cancelled) {
          setHiringManagers([]);
        }
      } catch {
        if (!cancelled) setHiringManagers([]);
      } finally {
        if (!cancelled) setLoading(false);
      }
    };
    load();
    return () => { cancelled = true; };
  }, []);

  return { hiringManagers, loading };
}
