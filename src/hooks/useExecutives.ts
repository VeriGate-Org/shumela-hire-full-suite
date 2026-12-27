'use client';

import { useState, useEffect } from 'react';
import { apiFetch } from '@/lib/api-fetch';

export interface ExecutiveOption {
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
 * Register #125: Executives who can be assigned to a requisition's sign-off chain at the
 * APPROVED_BY stage. The same `GET /api/auth/interviewers` answer `useHiringManagers`/
 * `useHrManagers` already read, filtered to the Executive rows ("Executive" is
 * `User.Role.EXECUTIVE.getDisplayName()`).
 */
export function filterExecutives(rows: InterviewerRow[]): ExecutiveOption[] {
  return rows
    .filter((r) => r.role === 'Executive')
    .map((r) => ({ id: String(r.id), name: r.name.trim() || r.email, email: r.email }));
}

export function useExecutives() {
  const [executives, setExecutives] = useState<ExecutiveOption[]>([]);
  const [loading, setLoading] = useState(true);

  useEffect(() => {
    let cancelled = false;
    const load = async () => {
      try {
        const response = await apiFetch('/api/auth/interviewers');
        if (response.ok) {
          const rows = await response.json();
          if (!cancelled) setExecutives(filterExecutives(rows));
        } else if (!cancelled) {
          setExecutives([]);
        }
      } catch {
        if (!cancelled) setExecutives([]);
      } finally {
        if (!cancelled) setLoading(false);
      }
    };
    load();
    return () => { cancelled = true; };
  }, []);

  return { executives, loading };
}
