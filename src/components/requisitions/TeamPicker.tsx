'use client';

import React from 'react';
import SearchableDropdown from '@/components/SearchableDropdown';
import type { TeamMember } from '@/hooks/useTeamCandidates';

interface TeamPickerProps {
  id: string;
  value: string[];
  onChange: (ids: string[]) => void;
  people: TeamMember[];
  loading: boolean;
  failed: boolean;
  /** People already on the team, so someone no longer offered still shows by name. */
  current?: TeamMember[];
}

/** Searchable multi-select of the people working on a requisition, searched by name, role or email. */
export default function TeamPicker({ id, value, onChange, people, loading, failed, current = [] }: TeamPickerProps) {
  const unlisted = value.filter((memberId) => !people.some((p) => p.id === memberId));
  const options = [
    ...people.map((p) => ({ value: p.id, label: p.name || p.email, description: `${p.role} · ${p.email}` })),
    // Someone added earlier who can no longer be picked stays on the team, and visible, until removed.
    ...unlisted.map((memberId) => {
      const known = current.find((p) => p.id === memberId);
      const fallback = loading || failed ? 'Team member' : 'No longer available';
      return { value: memberId, label: known?.name || fallback, description: known?.role ?? '' };
    }),
  ];

  return (
    <>
      <SearchableDropdown
        id={id}
        options={options}
        value={value}
        onChange={onChange}
        loading={loading}
        placeholder="Select team members"
        searchPlaceholder="Search by name, role or email"
      />
      {failed && (
        <p role="alert" className="mt-1 text-xs text-red-600 dark:text-red-400">
          Could not load the list of people. Refresh the page to try again.
        </p>
      )}
    </>
  );
}
