'use client';

import { useState, useEffect } from 'react';
import { apiFetch } from '@/lib/api-fetch';

export interface RecruiterOption {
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
 * Register #48 — the same `GET /api/auth/interviewers` answer `useHiringManagers` already reads,
 * filtered to the Recruiter row instead. "Recruiter" is `User.Role.RECRUITER.getDisplayName()`.
 */
export function filterRecruiters(rows: InterviewerRow[]): RecruiterOption[] {
  return rows
    .filter((r) => r.role === 'Recruiter')
    .map((r) => ({ id: String(r.id), name: r.name, email: r.email }));
}

export function useRecruiters() {
  const [recruiters, setRecruiters] = useState<RecruiterOption[]>([]);
  const [loading, setLoading] = useState(true);

  useEffect(() => {
    let cancelled = false;
    const load = async () => {
      try {
        const response = await apiFetch('/api/auth/interviewers');
        if (response.ok) {
          const rows = await response.json();
          if (!cancelled) setRecruiters(filterRecruiters(rows));
        } else if (!cancelled) {
          setRecruiters([]);
        }
      } catch {
        if (!cancelled) setRecruiters([]);
      } finally {
        if (!cancelled) setLoading(false);
      }
    };
    load();
    return () => { cancelled = true; };
  }, []);

  return { recruiters, loading };
}
