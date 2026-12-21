'use client';

import React, { useState, useRef, useEffect, useMemo } from 'react';

export interface DropdownOption {
  value: string;
  label: string;
  description?: string;
}

interface SearchableDropdownProps {
  options: DropdownOption[];
  /** Currently selected value(s). For multi-select pass an array, for single pass a string or array with one item. */
  value: string[];
  onChange: (value: string[]) => void;
  placeholder?: string;
  searchPlaceholder?: string;
  /** Allow multiple selections (default: true) */
  multi?: boolean;
  /** Show loading spinner when options are being fetched */
  loading?: boolean;
  disabled?: boolean;
  label?: string;
  required?: boolean;
  /**
   * Id of the button that opens the list, so a label elsewhere can point at it with htmlFor.
   * Without it the button is named from {@link label}, or from this placeholder.
   */
  id?: string;
}

export default function SearchableDropdown({
  options,
  value,
  onChange,
  placeholder = 'Select...',
  searchPlaceholder = 'Search',
  multi = true,
  loading = false,
  disabled = false,
  label,
  required = false,
  id,
}: SearchableDropdownProps) {
  const [isOpen, setIsOpen] = useState(false);
  const [search, setSearch] = useState('');
  const containerRef = useRef<HTMLDivElement>(null);
  const searchRef = useRef<HTMLInputElement>(null);
  const toggleRef = useRef<HTMLButtonElement>(null);

  // Close on outside click
  useEffect(() => {
    const handler = (e: MouseEvent) => {
      if (containerRef.current && !containerRef.current.contains(e.target as Node)) {
        setIsOpen(false);
        setSearch('');
      }
    };
    document.addEventListener('mousedown', handler);
    return () => document.removeEventListener('mousedown', handler);
  }, []);

  // Focus search when opened
  useEffect(() => {
    if (isOpen && searchRef.current) {
      searchRef.current.focus();
    }
  }, [isOpen]);

  const filtered = useMemo(() => {
    if (!search.trim()) return options;
    const q = search.toLowerCase();
    return options.filter(
      (o) =>
        o.label.toLowerCase().includes(q) ||
        (o.description ?? '').toLowerCase().includes(q),
    );
  }, [options, search]);

  const selectedOptions = useMemo(
    () => options.filter((o) => value.includes(o.value)),
    [options, value],
  );

  const toggleOption = (optionValue: string) => {
    if (multi) {
      const next = value.includes(optionValue)
        ? value.filter((v) => v !== optionValue)
        : [...value, optionValue];
      onChange(next);
    } else {
      onChange([optionValue]);
      setIsOpen(false);
      setSearch('');
    }
  };

  const close = () => {
    setIsOpen(false);
    setSearch('');
  };

  /** Escape closes the list from anywhere inside it and hands focus back to the button. */
  const onKeyDown = (e: React.KeyboardEvent) => {
    if (e.key === 'Escape' && isOpen) {
      e.stopPropagation();
      close();
      toggleRef.current?.focus();
    }
  };

  const removeChip = (optionValue: string, e: React.MouseEvent) => {
    e.stopPropagation();
    onChange(value.filter((v) => v !== optionValue));
  };

  return (
    <div ref={containerRef} className="relative" onKeyDown={onKeyDown}>
      {label && (
        <label className="block text-sm font-medium text-gray-700 mb-1">
          {label} {required && <span className="text-red-500">*</span>}
        </label>
      )}

      {/* Trigger / selected chips area */}
      <div
        onClick={() => !disabled && setIsOpen(!isOpen)}
        className={`w-full min-h-[38px] px-3 py-1.5 text-sm border rounded-control cursor-pointer flex flex-wrap items-center gap-1.5 ${
          disabled
            ? 'bg-gray-100 border-gray-200 cursor-not-allowed'
            : isOpen
              ? 'border-gold-400 ring-2 ring-gold-400'
              : 'border-gray-300 hover:border-gray-400'
        }`}
      >
        {selectedOptions.length === 0 ? (
          <span className="text-gray-400">{placeholder}</span>
        ) : (
          selectedOptions.map((opt) => (
            <span
              key={opt.value}
              className="inline-flex items-center gap-1 px-2 py-0.5 bg-blue-100 text-blue-800 rounded-full text-xs font-medium max-w-[180px]"
            >
              <span className="truncate">{opt.label}</span>
              {!disabled && (
                <button
                  type="button"
                  onClick={(e) => removeChip(opt.value, e)}
                  className="shrink-0 hover:text-blue-950"
                  aria-label={`Remove ${opt.label}`}
                >
                  ×
                </button>
              )}
            </span>
          ))
        )}

        {/* The chevron is the keyboard's way in: the area around it opens on click only. */}
        <button
          ref={toggleRef}
          id={id}
          type="button"
          disabled={disabled}
          aria-haspopup="listbox"
          aria-expanded={isOpen}
          aria-label={id ? undefined : label ?? placeholder}
          onClick={(e) => {
            e.stopPropagation();
            if (isOpen) close();
            else setIsOpen(true);
          }}
          className="ml-auto shrink-0 rounded-control p-0.5 text-gray-400 focus:outline-none focus-visible:ring-2 focus-visible:ring-gold-400"
        >
          <svg
            className={`w-4 h-4 transition-transform ${isOpen ? 'rotate-180' : ''}`}
            fill="none"
            viewBox="0 0 24 24"
            stroke="currentColor"
            strokeWidth={2}
            aria-hidden="true"
          >
            <path strokeLinecap="round" strokeLinejoin="round" d="M19 9l-7 7-7-7" />
          </svg>
        </button>
      </div>

      {/* Dropdown panel */}
      {isOpen && (
        <div className="absolute z-50 w-full mt-1 bg-card border border-border rounded-control shadow-lg">
          {/* Search input */}
          <div className="p-2 border-b border-border">
            <input
              ref={searchRef}
              type="text"
              value={search}
              onChange={(e) => setSearch(e.target.value)}
              placeholder={searchPlaceholder}
              aria-label={searchPlaceholder}
              className="w-full px-3 py-1.5 text-sm bg-background text-foreground border border-border rounded-control focus:outline-none focus:ring-2 focus:ring-gold-400"
            />
          </div>

          {/* Options list */}
          <div className="max-h-60 overflow-y-auto" role="listbox" aria-multiselectable={multi}>
            {loading ? (
              <div className="flex justify-center py-4">
                <div className="animate-spin rounded-full h-5 w-5 border-b-2 border-gold-500" />
              </div>
            ) : filtered.length === 0 ? (
              <div className="px-3 py-4 text-center text-sm text-muted-foreground">
                {search ? 'No results found' : 'No options available'}
              </div>
            ) : (
              filtered.map((option) => {
                const isSelected = value.includes(option.value);
                return (
                  <label
                    key={option.value}
                    // bg-blue-50 is a fixed light blue — the blue scale does not invert for dark
                    // mode the way gray and slate do. Paired with text-gray-900 below, which DOES
                    // invert and so turns light, every already-selected interviewer became white
                    // text on a near-white row: the rows you had picked were the ones you could
                    // not read. An accent tint keeps the selected state legible in both themes.
                    className={`flex items-center gap-3 px-3 py-2.5 cursor-pointer transition-colors ${
                      isSelected ? 'bg-primary/10' : 'hover:bg-accent'
                    }`}
                  >
                    <input
                      type="checkbox"
                      checked={isSelected}
                      onChange={() => toggleOption(option.value)}
                      className="rounded border-gray-300 text-blue-600 focus:ring-blue-500/60 shrink-0"
                    />
                    <div className="min-w-0 flex-1">
                      <p className={`text-sm ${isSelected ? 'font-medium text-foreground' : 'text-foreground/80'}`}>
                        {option.label}
                      </p>
                      {option.description && (
                        <p className="text-xs text-muted-foreground truncate">{option.description}</p>
                      )}
                    </div>
                  </label>
                );
              })
            )}
          </div>
        </div>
      )}
    </div>
  );
}
