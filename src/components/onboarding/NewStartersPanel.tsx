'use client';

import React, { useState } from 'react';
import Link from 'next/link';
import { NewStarter, onboardingService } from '@/services/onboardingService';
import { useToast } from '@/components/Toast';

interface NewStartersPanelProps {
  /** Null when the list could not be loaded, which is not the same as nobody starting. */
  starters: NewStarter[] | null;
  onStartOnboarding: (employeeId: string) => void;
  onChanged: () => void;
}

function formatStart(value: string | null): string {
  if (!value) return 'Start date not set';
  return `Starts ${new Date(value).toLocaleDateString('en-ZA', { day: 'numeric', month: 'short', year: 'numeric' })}`;
}

/** Everybody who accepted an offer, with the next step each one needs before day one. */
export default function NewStartersPanel({ starters, onStartOnboarding, onChanged }: NewStartersPanelProps) {
  const { toast } = useToast();
  const [editing, setEditing] = useState<string | null>(null);
  const [form, setForm] = useState({ hireDate: '', jobTitle: '', department: '' });
  const [saving, setSaving] = useState(false);

  const open = (starter: NewStarter) => {
    setEditing(starter.applicationId);
    setForm({
      hireDate: starter.startDate ?? '',
      jobTitle: starter.jobTitle ?? '',
      department: starter.department ?? '',
    });
  };

  const save = async (event: React.FormEvent) => {
    event.preventDefault();
    if (!editing) return;
    setSaving(true);
    try {
      const created = await onboardingService.createEmployee(editing, form);
      toast(`Employee record created${created.employeeNumber ? ` (${created.employeeNumber})` : ''}`, 'success');
      setEditing(null);
      onChanged();
    } catch (err) {
      toast(err instanceof Error ? err.message : 'Could not create the employee record', 'error');
    } finally {
      setSaving(false);
    }
  };

  return (
    <section aria-label="New starters" className="enterprise-card">
      <div className="flex items-baseline justify-between gap-3 px-5 py-4 border-b border-border">
        <h2 className="text-[0.8125rem] font-extrabold tracking-[-0.01em] text-foreground">New starters</h2>
        <span className="text-xs text-muted-foreground">Candidates who accepted an offer</span>
      </div>
      {starters === null ? (
        <p className="px-5 py-4 text-sm text-muted-foreground">New starters could not be loaded. Refresh to try again.</p>
      ) : starters.length === 0 ? (
        <p className="px-5 py-4 text-sm text-muted-foreground">Nobody has accepted an offer yet.</p>
      ) : (
        <ul className="divide-y divide-border">
          {starters.map((starter) => (
            <li key={starter.applicationId} className="px-5 py-3.5">
              <div className="flex items-center justify-between gap-3 flex-wrap">
                <div className="min-w-0">
                  <div className="text-sm font-bold text-foreground">{starter.name || 'Name not recorded'}</div>
                  <div className="text-xs text-muted-foreground">
                    {[starter.jobTitle, starter.department, formatStart(starter.startDate), starter.employeeNumber]
                      .filter(Boolean)
                      .join(' · ')}
                  </div>
                </div>
                {starter.checklistId ? (
                  <Link href={`/onboarding/${starter.checklistId}`} className="btn-secondary text-xs">
                    View checklist
                  </Link>
                ) : starter.employeeId ? (
                  <button type="button" onClick={() => onStartOnboarding(starter.employeeId!)} className="btn-cta text-xs">
                    Start onboarding
                  </button>
                ) : editing !== starter.applicationId ? (
                  <button type="button" onClick={() => open(starter)} className="btn-cta text-xs">
                    Create employee record
                  </button>
                ) : null}
              </div>
              {editing === starter.applicationId && (
                <form onSubmit={save} className="mt-3 grid grid-cols-1 sm:grid-cols-3 gap-3">
                  <label className="form-label">
                    Start date
                    <input
                      type="date"
                      required
                      value={form.hireDate}
                      onChange={(e) => setForm((f) => ({ ...f, hireDate: e.target.value }))}
                      className="form-input w-full mt-1"
                    />
                  </label>
                  <label className="form-label">
                    Job title
                    <input
                      value={form.jobTitle}
                      onChange={(e) => setForm((f) => ({ ...f, jobTitle: e.target.value }))}
                      className="form-input w-full mt-1"
                    />
                  </label>
                  <label className="form-label">
                    Department
                    <input
                      value={form.department}
                      onChange={(e) => setForm((f) => ({ ...f, department: e.target.value }))}
                      className="form-input w-full mt-1"
                    />
                  </label>
                  <div className="sm:col-span-3 flex justify-end gap-2">
                    <button type="button" onClick={() => setEditing(null)} className="btn-secondary text-xs">
                      Cancel
                    </button>
                    <button type="submit" disabled={saving} className="btn-cta text-xs disabled:opacity-50">
                      {saving ? 'Creating…' : 'Create record'}
                    </button>
                  </div>
                </form>
              )}
            </li>
          ))}
        </ul>
      )}
    </section>
  );
}
