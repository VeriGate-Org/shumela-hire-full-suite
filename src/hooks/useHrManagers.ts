'use client';

import { useState, useEffect } from 'react';
import { apiFetch } from '@/lib/api-fetch';

export interface HrManagerOption {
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
 * HR Managers who can approve a requisition, or be a department's default approver. The same
 * `GET /api/auth/interviewers` answer `useRecruiters` reads, filtered to the HR Manager rows
 * ("HR Manager" is `User.Role.HR_MANAGER.getDisplayName()`).
 */
export function filterHrManagers(rows: InterviewerRow[]): HrManagerOption[] {
  return rows
    .filter((r) => r.role === 'HR Manager')
    .map((r) => ({ id: String(r.id), name: r.name.trim() || r.email, email: r.email }));
}

export function useHrManagers() {
  const [hrManagers, setHrManagers] = useState<HrManagerOption[]>([]);
  const [loading, setLoading] = useState(true);

  useEffect(() => {
    let cancelled = false;
    const load = async () => {
      try {
        const response = await apiFetch('/api/auth/interviewers');
        if (response.ok) {
          const rows = await response.json();
          if (!cancelled) setHrManagers(filterHrManagers(rows));
        } else if (!cancelled) {
          setHrManagers([]);
        }
      } catch {
        if (!cancelled) setHrManagers([]);
      } finally {
        if (!cancelled) setLoading(false);
      }
    };
    load();
    return () => { cancelled = true; };
  }, []);

  return { hrManagers, loading };
}
