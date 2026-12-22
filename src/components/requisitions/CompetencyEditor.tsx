'use client';

import { useState } from 'react';
import { PlusIcon, TrashIcon } from '@heroicons/react/24/outline';
import { RequisitionCompetency, CompetencyCategory } from '@/types/workflow';

const CATEGORIES: { value: CompetencyCategory; label: string }[] = [
  { value: 'LEADERSHIP', label: 'Leadership' },
  { value: 'TECHNICAL', label: 'Technical' },
  { value: 'BEHAVIOURAL', label: 'Behavioural' },
];

interface CompetencyEditorProps {
  value: RequisitionCompetency[];
  onChange: (next: RequisitionCompetency[]) => void;
  /** Named competencies pre-populated from the linked job profile's UCF list — shown with a
   *  "from job profile" badge rather than looking identical to a hand-typed one. */
  fromJobProfile?: Set<string>;
  /** Behavioural competencies the profile specifies but this list is currently missing —
   *  register #45's warning, surfaced here rather than computed-and-never-shown. */
  missingFromProfile?: string[];
}

/** Add/remove/reorder-free list editor for a requisition's leadership/technical/behavioural
 *  competencies — register #45. Three category groups, since the categories don't share a taxonomy
 *  with each other or with the job profile's own fixed 12-item UCF list. */
export default function CompetencyEditor({
  value,
  onChange,
  fromJobProfile,
  missingFromProfile,
}: CompetencyEditorProps) {
  const [drafts, setDrafts] = useState<Record<CompetencyCategory, string>>({
    LEADERSHIP: '',
    TECHNICAL: '',
    BEHAVIOURAL: '',
  });

  const byCategory = (category: CompetencyCategory) => value.filter((c) => c.category === category);

  const addCompetency = (category: CompetencyCategory) => {
    const name = drafts[category].trim();
    if (!name) return;
    onChange([...value, { category, competencyName: name, required: true }]);
    setDrafts((prev) => ({ ...prev, [category]: '' }));
  };

  const removeCompetency = (category: CompetencyCategory, competencyName: string) => {
    onChange(value.filter((c) => !(c.category === category && c.competencyName === competencyName)));
  };

  return (
    <div className="space-y-4">
      {missingFromProfile && missingFromProfile.length > 0 && (
        <div className="rounded-[2px] border border-amber-300 bg-amber-50 px-3 py-2 text-xs text-amber-800">
          On the linked job profile but missing here: {missingFromProfile.join(', ')}
        </div>
      )}
      {CATEGORIES.map(({ value: category, label }) => (
        <div key={category}>
          <p className="text-xs font-medium text-gray-500 uppercase tracking-[0.05em] mb-1.5">{label}</p>
          <ul className="space-y-1 mb-2">
            {byCategory(category).map((c) => (
              <li
                key={c.competencyName}
                className="flex items-center justify-between gap-2 rounded-[2px] border border-gray-200 dark:border-gray-700 px-2.5 py-1.5 text-sm"
              >
                <span className="flex items-center gap-2">
                  {c.competencyName}
                  {fromJobProfile?.has(c.competencyName) && (
                    <span className="text-[10px] font-medium uppercase tracking-wide text-primary bg-primary/10 rounded px-1.5 py-0.5">
                      From job profile
                    </span>
                  )}
                </span>
                <button
                  type="button"
                  onClick={() => removeCompetency(category, c.competencyName)}
                  className="text-gray-400 hover:text-red-500"
                  aria-label={`Remove ${c.competencyName}`}
                >
                  <TrashIcon className="h-4 w-4" />
                </button>
              </li>
            ))}
          </ul>
          <div className="flex gap-2">
            <input
              type="text"
              value={drafts[category]}
              onChange={(e) => setDrafts((prev) => ({ ...prev, [category]: e.target.value }))}
              onKeyDown={(e) => { if (e.key === 'Enter') { e.preventDefault(); addCompetency(category); } }}
              placeholder={`Add a ${label.toLowerCase()} competency`}
              className="flex-1 px-3 py-1.5 text-sm border border-gray-200 dark:border-gray-700 rounded-[2px] bg-white dark:bg-charcoal text-gray-900"
            />
            <button
              type="button"
              onClick={() => addCompetency(category)}
              className="inline-flex items-center gap-1 px-2.5 py-1.5 text-sm text-primary hover:bg-primary/5 rounded-[2px]"
            >
              <PlusIcon className="h-4 w-4" /> Add
            </button>
          </div>
        </div>
      ))}
    </div>
  );
}
