'use client';

import React, { useCallback, useEffect, useMemo, useState } from 'react';
import { ArrowLeftIcon } from '@heroicons/react/24/outline';
import WizardShell, { WizardStep } from '@/components/WizardShell';
import { apiFetch, refusalMessage } from '@/lib/api-fetch';
import { useToast } from '@/components/Toast';
import { jobBoardService } from '@/services/jobBoardService';
import { AvailableBoard } from '@/types/jobBoard';
import { RequisitionData } from '@/types/workflow';
import { useEmploymentTypes, useExperienceLevels } from '@/hooks/useLookups';
import { sanitizeHtmlForRender } from '@/lib/richText';
import { channelNote, initialChannelSelection, orderChannels } from './publishChannels';

/**
 * Raising a vacancy from an approved requisition and sending it for approval.
 *
 * <p>Every job detail comes from the requisition and is shown read-only: the requisition is what
 * was approved, so the advert says exactly that. The only choice made here is where it is
 * advertised. The server builds the posting itself from the requisition
 * (`/api/job-postings/from-requisition`), so the read-only screen and what gets published cannot
 * drift apart.
 *
 * <p>Nothing goes live here. An HR Manager or Administrator other than the person raising it
 * approves the posting, and approving it publishes it to the channels chosen in this wizard.
 */

const STEPS: WizardStep[] = [
  { id: 'requisition', label: 'Requisition', description: 'Approved requisition' },
  { id: 'details', label: 'Details', description: 'From the requisition' },
  { id: 'channels', label: 'Channels', description: 'Where it is advertised' },
  { id: 'review', label: 'Review', description: 'Review and submit' },
];

interface PreviewPosting {
  title?: string;
  department?: string;
  location?: string;
  employmentType?: string;
  experienceLevel?: string;
  positionsAvailable?: number;
  applicationDeadline?: string | null;
  description?: string;
  requirements?: string | null;
  benefits?: string | null;
  salaryMin?: number | null;
  salaryMax?: number | null;
  salaryCurrency?: string;
}

interface Preview {
  posting: PreviewPosting;
  existingPostings: { id: string; title?: string; status?: string }[];
}

interface SubmitResult {
  posting: { id: string };
}

type Board = AvailableBoard & { status?: string };

interface Props {
  /** Pre-selects a requisition, e.g. when arriving from a requisition's "Create Job Posting". */
  initialRequisitionId?: string;
  onSubmitted: (postingId: string) => void;
  onCancel: () => void;
}

/** FULL_TIME → "Full time", for when the lookup list has not loaded. */
const humanise = (value?: string) =>
  value ? value.charAt(0) + value.slice(1).toLowerCase().replace(/_/g, ' ') : '—';

const money = (value?: number | null, currency = 'ZAR') =>
  value == null ? null : `${currency} ${Number(value).toLocaleString('en-ZA')}`;

export default function PublishFromRequisitionWizard({ initialRequisitionId, onSubmitted, onCancel }: Props) {
  const { toast } = useToast();
  const { employmentTypes } = useEmploymentTypes();
  const { experienceLevels } = useExperienceLevels();

  const [step, setStep] = useState(0);
  const [requisitions, setRequisitions] = useState<RequisitionData[]>([]);
  const [loadingRequisitions, setLoadingRequisitions] = useState(true);
  const [requisitionId, setRequisitionId] = useState(initialRequisitionId ?? '');
  const [search, setSearch] = useState('');

  const [preview, setPreview] = useState<Preview | null>(null);
  const [previewError, setPreviewError] = useState<string | null>(null);

  const [boards, setBoards] = useState<Board[]>([]);
  const [selected, setSelected] = useState<Set<string>>(new Set());
  const [loadingBoards, setLoadingBoards] = useState(true);

  const [submitting, setSubmitting] = useState(false);
  const [problem, setProblem] = useState<string | null>(null);

  useEffect(() => {
    let cancelled = false;
    (async () => {
      try {
        const response = await apiFetch('/api/requisitions?status=APPROVED&size=200&sort=createdAt,desc');
        const data = response.ok ? await response.json() : null;
        const list: RequisitionData[] = Array.isArray(data) ? data : data?.content ?? [];
        if (!cancelled) setRequisitions(list);
      } catch {
        if (!cancelled) setRequisitions([]);
      } finally {
        if (!cancelled) setLoadingRequisitions(false);
      }
    })();
    (async () => {
      try {
        const list = orderChannels(await jobBoardService.getAvailableBoards()) as Board[];
        if (!cancelled) {
          setBoards(list);
          setSelected(initialChannelSelection(list));
        }
      } catch {
        if (!cancelled) toast('Could not load the publishing channels from Settings.', 'error');
      } finally {
        if (!cancelled) setLoadingBoards(false);
      }
    })();
    return () => { cancelled = true; };
  }, [toast]);

  const loadPreview = useCallback(async (id: string) => {
    setPreview(null);
    setPreviewError(null);
    if (!id) return;
    try {
      const response = await apiFetch(`/api/job-postings/from-requisition/${encodeURIComponent(id)}/preview`);
      if (!response.ok) {
        setPreviewError(await refusalMessage(response));
        return;
      }
      setPreview(await response.json());
    } catch {
      setPreviewError('The requisition could not be loaded.');
    }
  }, []);

  useEffect(() => { void loadPreview(requisitionId); }, [requisitionId, loadPreview]);

  const filtered = useMemo(() => {
    const term = search.trim().toLowerCase();
    if (!term) return requisitions;
    return requisitions.filter((r) =>
      [r.jobTitle, r.department, r.location].some((v) => v?.toLowerCase().includes(term)));
  }, [requisitions, search]);

  const selectedRequisition = requisitions.find((r) => r.id === requisitionId);

  const canProceed =
    step === 0 ? Boolean(requisitionId && preview && !previewError)
      : step === 2 ? selected.size > 0
        : true;

  const toggle = (type: string) =>
    setSelected((prev) => {
      const next = new Set(prev);
      if (next.has(type)) next.delete(type); else next.add(type);
      return next;
    });

  const submit = async () => {
    setSubmitting(true);
    setProblem(null);
    try {
      const response = await apiFetch('/api/job-postings/from-requisition', {
        method: 'POST',
        body: JSON.stringify({ requisitionId, boardTypes: [...selected] }),
      });
      if (!response.ok) {
        setProblem(await refusalMessage(response));
        return;
      }
      const result: SubmitResult = await response.json();
      toast('Job posting sent for approval', 'success');
      onSubmitted(result.posting.id);
    } catch {
      setProblem('The job posting could not be sent for approval. Nothing was saved.');
    } finally {
      setSubmitting(false);
    }
  };

  const label = (options: { value: string; label: string }[] | undefined, value?: string) =>
    options?.find((o) => o.value === value)?.label ?? humanise(value);

  const p = preview?.posting;
  const salary = p && (p.salaryMin != null || p.salaryMax != null)
    ? [money(p.salaryMin, p.salaryCurrency), money(p.salaryMax, p.salaryCurrency)].filter(Boolean).join(' – ')
    : 'Not stated';

  const details: { label: string; value: string }[] = p ? [
    { label: 'Job title', value: p.title || '—' },
    { label: 'Department', value: p.department || '—' },
    { label: 'Location', value: p.location || '—' },
    { label: 'Employment type', value: label(employmentTypes, p.employmentType) },
    { label: 'Experience level', value: label(experienceLevels, p.experienceLevel) },
    { label: 'Positions available', value: String(p.positionsAvailable ?? 1) },
    { label: 'Application deadline', value: p.applicationDeadline ? new Date(p.applicationDeadline).toLocaleString('en-ZA') : 'No deadline' },
    { label: 'Salary', value: salary },
  ] : [];

  const renderRequisitionStep = () => (
    <div className="space-y-4">
      <p className="text-sm text-muted-foreground">
        A job posting is raised from an approved requisition. Its details are taken from the requisition and cannot be changed here.
      </p>
      <input
        type="search"
        value={search}
        onChange={(e) => setSearch(e.target.value)}
        placeholder="Search approved requisitions by title, department or location"
        aria-label="Search approved requisitions"
        className="w-full px-3.5 py-2.5 text-sm border border-border rounded-control bg-card text-foreground focus:outline-none focus:ring-2 focus:ring-ring/40"
      />
      {loadingRequisitions ? (
        <p className="text-sm text-muted-foreground">Loading approved requisitions…</p>
      ) : filtered.length === 0 ? (
        <p className="text-sm text-muted-foreground">
          {requisitions.length === 0
            ? 'There are no approved requisitions. A requisition must be approved before it can be advertised.'
            : 'No approved requisition matches that search.'}
        </p>
      ) : (
        <ul role="radiogroup" aria-label="Approved requisitions" className="divide-y divide-border border border-border rounded-card max-h-96 overflow-y-auto">
          {filtered.map((r) => (
            <li key={r.id}>
              <label className="flex items-start gap-3 px-4 py-3 cursor-pointer hover:bg-accent">
                <input
                  type="radio"
                  name="requisition"
                  value={r.id}
                  checked={requisitionId === r.id}
                  onChange={() => setRequisitionId(r.id)}
                  className="mt-1"
                />
                <span>
                  <span className="block text-sm font-semibold text-foreground">{r.jobTitle}</span>
                  <span className="block text-xs text-muted-foreground">
                    {[r.department, r.location].filter(Boolean).join(' · ')}
                  </span>
                </span>
              </label>
            </li>
          ))}
        </ul>
      )}
      {previewError && <p role="alert" className="text-sm text-red-600">{previewError}</p>}
      {preview && preview.existingPostings.length > 0 && (
        <p role="status" className="text-sm text-amber-700 dark:text-amber-400">
          This requisition already has {preview.existingPostings.length} job posting
          {preview.existingPostings.length === 1 ? '' : 's'}. Submitting creates another.
        </p>
      )}
    </div>
  );

  const renderDetails = () => (
    <div className="space-y-5" data-testid="requisition-details">
      <p className="text-sm text-muted-foreground">
        From requisition <span className="font-semibold text-foreground">{selectedRequisition?.jobTitle ?? p?.title}</span>. Read-only: change the requisition to change these.
      </p>
      {renderDetailFields()}
    </div>
  );

  /** Every job detail. Shared by the Details and Review steps, so both always say the same thing. */
  const renderDetailFields = () => (
    <div className="space-y-5">
      <dl className="grid grid-cols-1 sm:grid-cols-2 gap-3">
        {details.map((d) => (
          <div key={d.label} className="bg-muted border border-border rounded-[2px] p-3">
            <dt className="text-[10px] font-medium text-muted-foreground uppercase tracking-[0.05em] mb-1">{d.label}</dt>
            <dd className="text-sm font-medium text-foreground">{d.value}</dd>
          </div>
        ))}
      </dl>
      <div>
        <h3 className="text-[10px] font-medium text-muted-foreground uppercase tracking-[0.05em] mb-1">Description</h3>
        {p?.description ? (
          <div className="prose prose-sm max-w-none text-foreground dark:prose-invert"
            dangerouslySetInnerHTML={{ __html: sanitizeHtmlForRender(p.description) }} />
        ) : (
          <p className="text-sm text-muted-foreground">No description on the requisition.</p>
        )}
      </div>
      <div className="grid grid-cols-1 sm:grid-cols-2 gap-3">
        <div>
          <h3 className="text-[10px] font-medium text-muted-foreground uppercase tracking-[0.05em] mb-1">Requirements</h3>
          <p className="text-sm text-muted-foreground">{p?.requirements || 'Not recorded on the requisition.'}</p>
        </div>
        <div>
          <h3 className="text-[10px] font-medium text-muted-foreground uppercase tracking-[0.05em] mb-1">Benefits</h3>
          <p className="text-sm text-muted-foreground">{p?.benefits || 'Not recorded on the requisition.'}</p>
        </div>
      </div>
    </div>
  );

  const renderChannels = (readOnly = false) => (
    <div className="space-y-3">
      {!readOnly && (
        <p className="text-sm text-muted-foreground">
          Pre-selected from Settings. Untick any you don&apos;t want, or add more.
        </p>
      )}
      {loadingBoards ? (
        <p className="text-sm text-muted-foreground">Loading channels…</p>
      ) : (
        <ul className="grid grid-cols-1 sm:grid-cols-2 gap-3" aria-label="Publishing channels">
          {(readOnly ? boards.filter((b) => selected.has(b.type)) : boards).map((b) => (
            <li key={b.type}>
              <label className={`flex items-start gap-3 p-3 border rounded-card ${selected.has(b.type) ? 'border-cta bg-cta/5' : 'border-border'} ${readOnly ? '' : 'cursor-pointer hover:bg-accent'}`}>
                {!readOnly && (
                  <input
                    type="checkbox"
                    checked={selected.has(b.type)}
                    onChange={() => toggle(b.type)}
                    className="mt-1"
                    aria-label={b.displayName}
                  />
                )}
                <span>
                  <span className="block text-sm font-semibold text-foreground">
                    {b.displayName}
                    {b.isDefaultApproved && <span className="ml-2 text-[10px] font-medium uppercase text-muted-foreground">Default</span>}
                  </span>
                  <span className="block text-xs text-muted-foreground">{channelNote(b)}</span>
                </span>
              </label>
            </li>
          ))}
        </ul>
      )}
      {!readOnly && selected.size === 0 && !loadingBoards && (
        <p role="alert" className="text-sm text-red-600">Select at least one channel.</p>
      )}
    </div>
  );

  const renderReview = () => (
    <div className="space-y-6" data-testid="posting-review">
      <p className="text-sm text-muted-foreground">Nothing is advertised yet. An HR Manager or Administrator other than you must approve it first.</p>
      <section aria-labelledby="review-details">
        <h2 id="review-details" className="text-sm font-semibold text-foreground mb-2">Details</h2>
        {renderDetailFields()}
      </section>
      <section aria-labelledby="review-channels" className="border-t border-border pt-5">
        <div className="flex items-center justify-between gap-3 mb-2">
          <h2 id="review-channels" className="text-sm font-semibold text-foreground">Channels: published here on approval</h2>
          <button type="button" onClick={() => setStep(2)} disabled={submitting} className="text-xs font-medium text-primary hover:underline">
            Change channels
          </button>
        </div>
        {renderChannels(true)}
      </section>
      {problem && <p role="alert" className="text-sm text-red-600">{problem}</p>}
    </div>
  );

  const footer = step === STEPS.length - 1 ? (
    <div className="flex items-center justify-between px-6 py-4 border-t border-border">
      <button
        onClick={() => setStep((s) => s - 1)}
        disabled={submitting}
        className="inline-flex items-center gap-1.5 px-4 py-2 text-sm font-medium text-muted-foreground border border-border rounded-full hover:bg-muted transition-colors"
      >
        <ArrowLeftIcon className="w-3.5 h-3.5" />
        Back
      </button>
      <div className="flex items-center gap-2">
        <button onClick={onCancel} disabled={submitting} className="px-4 py-2 text-sm text-muted-foreground hover:text-foreground">
          Cancel
        </button>
        <button
          onClick={() => { void submit(); }}
          disabled={submitting || selected.size === 0 || !preview}
          className="inline-flex items-center gap-1.5 px-5 py-2 text-sm font-semibold bg-cta text-cta-foreground rounded-full hover:bg-cta/90 transition-colors disabled:opacity-40 disabled:cursor-not-allowed"
        >
          {submitting ? 'Submitting…' : 'Submit for approval'}
        </button>
      </div>
    </div>
  ) : undefined;

  return (
    <WizardShell
      steps={STEPS}
      currentStep={step}
      onNext={() => setStep((s) => Math.min(s + 1, STEPS.length - 1))}
      onBack={() => setStep((s) => Math.max(s - 1, 0))}
      canProceed={canProceed}
      title="New Job Posting"
      subtitle="Choose an approved requisition, then where to advertise it"
      footer={footer}
      maxWidth="4xl"
      onClose={onCancel}
    >
      {step === 0 && renderRequisitionStep()}
      {step === 1 && renderDetails()}
      {step === 2 && renderChannels()}
      {step === 3 && renderReview()}
    </WizardShell>
  );
}
