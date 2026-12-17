'use client';

import React, { useMemo, useState } from 'react';
import { JobProfileVersion, REQUIREMENT_CATEGORY_LABELS } from '@/types/jobProfile';
import {
  diffScalarFields,
  diffRichTextFields,
  diffKpaSections,
  diffRequirements,
  diffCompetencies,
  ListDiffEntry,
} from '@/lib/jobProfileDiff';

interface JobProfileVersionCompareProps {
  /** Already-loaded full version history — the list endpoint returns full content, so no
   *  second fetch is needed to compare two versions that are both already in this array. */
  versions: JobProfileVersion[];
  className?: string;
}

const KIND_BADGE: Record<string, string> = {
  added: 'bg-green-100 text-green-800 border-green-300',
  removed: 'bg-red-100 text-red-700 border-red-300',
  changed: 'bg-amber-100 text-amber-800 border-amber-300',
};

function Badge({ kind }: { kind: 'added' | 'removed' | 'changed' }) {
  const label = kind.charAt(0).toUpperCase() + kind.slice(1);
  return (
    <span className={`text-[10px] font-semibold uppercase tracking-wide px-1.5 py-0.5 rounded-full border ${KIND_BADGE[kind]}`}>
      {label}
    </span>
  );
}

const JobProfileVersionCompare: React.FC<JobProfileVersionCompareProps> = ({ versions, className = '' }) => {
  const sorted = useMemo(
    () => [...versions].sort((a, b) => b.versionNumber - a.versionNumber),
    [versions],
  );

  // Default: current vs. the version immediately before it — matching the walkthrough's framing
  // ("before re-approving", i.e. comparing what's about to go live against what's currently live).
  const [afterNumber, setAfterNumber] = useState<number>(sorted[0]?.versionNumber ?? 0);
  const [beforeNumber, setBeforeNumber] = useState<number>(sorted[1]?.versionNumber ?? sorted[0]?.versionNumber ?? 0);

  const before = sorted.find((v) => v.versionNumber === beforeNumber);
  const after = sorted.find((v) => v.versionNumber === afterNumber);

  if (sorted.length < 2) {
    return (
      <div className={`text-center p-6 text-muted-foreground text-sm ${className}`}>
        Need at least two versions to compare.
      </div>
    );
  }

  if (!before || !after) {
    return null;
  }

  const scalarDiffs = diffScalarFields(before, after);
  const richTextDiffs = diffRichTextFields(before, after).filter((d) => d.changed);
  const kpaDiffs = diffKpaSections(before, after).filter((d) => d.kind !== 'unchanged');
  const requirementDiffs = diffRequirements(before, after).filter((d) => d.kind !== 'unchanged');
  const competencyDiffs = diffCompetencies(before, after).filter((d) => d.kind !== 'unchanged');

  const nothingChanged =
    scalarDiffs.length === 0 && richTextDiffs.length === 0 && kpaDiffs.length === 0 &&
    requirementDiffs.length === 0 && competencyDiffs.length === 0;

  return (
    <div className={className}>
      <div className="flex items-center gap-3 mb-4 text-sm">
        <label className="flex items-center gap-1.5 text-muted-foreground">
          Compare
          <select
            value={beforeNumber}
            onChange={(e) => setBeforeNumber(Number(e.target.value))}
            className="border border-border rounded-control px-2 py-1 text-foreground"
          >
            {sorted.map((v) => (
              <option key={v.versionNumber} value={v.versionNumber}>Version {v.versionNumber}</option>
            ))}
          </select>
        </label>
        <span className="text-muted-foreground">with</span>
        <select
          value={afterNumber}
          onChange={(e) => setAfterNumber(Number(e.target.value))}
          className="border border-border rounded-control px-2 py-1 text-foreground"
        >
          {sorted.map((v) => (
            <option key={v.versionNumber} value={v.versionNumber}>Version {v.versionNumber}</option>
          ))}
        </select>
      </div>

      {nothingChanged ? (
        <div className="text-center p-6 text-muted-foreground text-sm border border-dashed border-border rounded-card">
          No content differs between version {beforeNumber} and version {afterNumber}.
        </div>
      ) : (
        <div className="space-y-4">
          {scalarDiffs.length > 0 && (
            <div className="border border-border rounded-card p-3">
              <h4 className="text-xs font-semibold text-foreground mb-2">Changed fields</h4>
              <div className="space-y-1.5">
                {scalarDiffs.map((d) => (
                  <div key={d.field} className="text-xs grid grid-cols-[auto_1fr_auto_1fr] gap-x-2 items-baseline">
                    <span className="text-muted-foreground font-medium">{d.label}:</span>
                    <span className="text-red-700 bg-red-50 px-1 rounded line-through">{d.before || '(empty)'}</span>
                    <span className="text-muted-foreground">→</span>
                    <span className="text-green-700 bg-green-50 px-1 rounded">{d.after || '(empty)'}</span>
                  </div>
                ))}
              </div>
            </div>
          )}

          {richTextDiffs.map((d) => (
            <div key={d.field} className="border border-border rounded-card p-3">
              <h4 className="text-xs font-semibold text-foreground mb-2">{d.label}</h4>
              <p className="text-xs leading-relaxed">
                {d.parts.map((part, i) => (
                  <span
                    key={i}
                    className={
                      part.added
                        ? 'bg-green-100 text-green-800'
                        : part.removed
                        ? 'bg-red-100 text-red-700 line-through'
                        : 'text-foreground'
                    }
                  >
                    {part.value}
                  </span>
                ))}
              </p>
            </div>
          ))}

          {kpaDiffs.length > 0 && (
            <div className="border border-border rounded-card p-3">
              <h4 className="text-xs font-semibold text-foreground mb-2">Key Performance Areas</h4>
              <div className="space-y-2">
                {kpaDiffs.map((d) => (
                  <ListDiffRow key={d.key} entry={d} render={(kpa) => (
                    <>
                      <span className="font-medium">{kpa.category}{kpa.subheading ? ` — ${kpa.subheading}` : ''}:</span>{' '}
                      {kpa.objectives.join('; ')}
                    </>
                  )} />
                ))}
              </div>
            </div>
          )}

          {requirementDiffs.length > 0 && (
            <div className="border border-border rounded-card p-3">
              <h4 className="text-xs font-semibold text-foreground mb-2">Basic Requirements</h4>
              <div className="space-y-2">
                {requirementDiffs.map((d) => (
                  <ListDiffRow key={d.key} entry={d} render={(r) => (
                    <>
                      <span className="font-medium">{REQUIREMENT_CATEGORY_LABELS[r.category]}:</span>{' '}
                      {r.text} <span className="text-muted-foreground">({r.rating})</span>
                    </>
                  )} />
                ))}
              </div>
            </div>
          )}

          {competencyDiffs.length > 0 && (
            <div className="border border-border rounded-card p-3">
              <h4 className="text-xs font-semibold text-foreground mb-2">UCF Competency Profile</h4>
              <div className="space-y-2">
                {competencyDiffs.map((d) => (
                  <ListDiffRow key={d.key} entry={d} render={(c) => (
                    <>
                      <span className="font-medium">{c.competencyName}</span>{' '}
                      <span className="text-muted-foreground">({c.rating})</span>
                    </>
                  )} />
                ))}
              </div>
            </div>
          )}
        </div>
      )}
    </div>
  );
};

/** One row of an added/removed/changed list diff — shows the after-state for added/changed,
 *  the before-state for removed, with both shown for "changed" so the actual delta is visible. */
function ListDiffRow<T>({ entry, render }: { entry: ListDiffEntry<T>; render: (item: T) => React.ReactNode }) {
  return (
    <div className="text-xs flex items-start gap-2">
      <Badge kind={entry.kind as 'added' | 'removed' | 'changed'} />
      <div className="flex-1">
        {entry.kind === 'changed' ? (
          <div className="space-y-0.5">
            <div className="text-red-700 bg-red-50 px-1 rounded line-through">{render(entry.before as T)}</div>
            <div className="text-green-700 bg-green-50 px-1 rounded">{render(entry.after as T)}</div>
          </div>
        ) : (
          <div className={entry.kind === 'removed' ? 'text-red-700' : 'text-green-700'}>
            {render((entry.after ?? entry.before) as T)}
          </div>
        )}
      </div>
    </div>
  );
}

export default JobProfileVersionCompare;
