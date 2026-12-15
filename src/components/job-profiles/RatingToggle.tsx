'use client';

import React from 'react';

interface RatingToggleProps<T extends string> {
  value: T | null;
  options: [T, T];
  labels: [string, string];
  onChange: (value: T) => void;
  ariaLabel?: string;
}

/**
 * A 2-option rating control (Essential/Desirable, Essential/Important) — distinct from a binary
 * on/off ToggleSwitch, since there's no "off" state for either pair. No existing component in this
 * codebase does a 2-option (not binary) toggle, so this is shared across the Basic Requirements
 * tables and the UCF Competency Profile checklist rather than duplicated per consumer.
 */
export default function RatingToggle<T extends string>({
  value,
  options,
  labels,
  onChange,
  ariaLabel,
}: RatingToggleProps<T>) {
  return (
    <div className="inline-flex rounded-full border border-border overflow-hidden" role="group" aria-label={ariaLabel}>
      {options.map((option, i) => (
        <button
          key={option}
          type="button"
          aria-pressed={value === option}
          onClick={() => onChange(option)}
          className={`px-2.5 py-1 text-xs font-medium transition-colors ${
            value === option
              ? 'bg-cta text-cta-foreground'
              : 'bg-transparent text-muted-foreground hover:bg-accent'
          } ${i === 0 ? '' : 'border-l border-border'}`}
        >
          {labels[i]}
        </button>
      ))}
    </div>
  );
}
