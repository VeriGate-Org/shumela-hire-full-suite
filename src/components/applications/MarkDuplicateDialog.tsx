'use client';

import React, { useCallback, useEffect, useState } from 'react';
import { apiFetch, refusalMessage } from '@/lib/api-fetch';
import Modal from '@/components/Modal';

interface OtherApplication {
  id: string;
  jobTitle?: string;
  statusDisplayName?: string;
  status?: string;
  submittedAt?: string;
}

interface MarkDuplicateDialogProps {
  open: boolean;
  /** The application being folded away. */
  applicationId: string;
  /** Whose other applications to offer as the original. */
  applicantId?: string;
  candidateName?: string;
  onCancel: () => void;
  onDone: () => void;
}

/**
 * Record that this application duplicates another one by the same candidate.
 *
 * <p>Register #133. The stage `PipelineStage.DUPLICATE` has existed since the pipeline was built
 * with nothing able to write it. What stood in its place was an AI duplicate-detection panel that
 * could not read the talent pool at all — no repository was injected — and answered "No duplicate
 * candidates detected." to everyone who asked. It was live for IDC in production. That is deleted;
 * this records a duplicate a person has actually found.
 *
 * <p>Built on `Modal` rather than `ConfirmDialog`, because the original must be *chosen* rather than
 * typed: an id typed by hand is the one way a mis-click ends a live candidacy against the wrong
 * record. The server validates that the original belongs to the same applicant, but a picker means
 * the question never arises. The first draft of this hand-rolled its own overlay and
 * `modalOverlayRatchet.test.ts` refused it — correctly, since `Modal` already brings the focus trap,
 * Escape handling and scroll lock that a hand-rolled one would have had to remember.
 */
export default function MarkDuplicateDialog({
  open,
  applicationId,
  applicantId,
  candidateName,
  onCancel,
  onDone,
}: MarkDuplicateDialogProps) {
  const [others, setOthers] = useState<OtherApplication[]>([]);
  const [loading, setLoading] = useState(false);
  const [originalId, setOriginalId] = useState('');
  const [reason, setReason] = useState('');
  const [saving, setSaving] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const load = useCallback(async () => {
    if (!applicantId) return;
    setLoading(true);
    setError(null);
    try {
      const response = await apiFetch(`/api/applications/applicant/${applicantId}`);
      if (!response.ok) throw new Error(await refusalMessage(response));
      const data = await response.json();
      const list: OtherApplication[] = Array.isArray(data) ? data : data.content ?? [];
      // Never offer this application as its own original — the server refuses it, and showing it
      // invites the mistake.
      setOthers(list.filter((a) => String(a.id) !== String(applicationId)));
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Could not load this candidate’s applications');
    } finally {
      setLoading(false);
    }
  }, [applicantId, applicationId]);

  useEffect(() => {
    if (!open) return;
    setOriginalId('');
    setReason('');
    setError(null);
    void load();
  }, [open, load]);

  const submit = async () => {
    setSaving(true);
    setError(null);
    try {
      const params = new URLSearchParams({
        rejectionStage: 'DUPLICATE',
        reason: reason.trim(),
        duplicateOfApplicationId: originalId,
      });
      const response = await apiFetch(
        `/api/pipeline/applications/${applicationId}/reject?${params.toString()}`,
        { method: 'POST' },
      );
      if (!response.ok) throw new Error(await refusalMessage(response));
      onDone();
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Could not mark this application as a duplicate');
    } finally {
      setSaving(false);
    }
  };

  const blocked = saving || !originalId || !reason.trim();

  return (
    <Modal
      open={open}
      onClose={onCancel}
      title="Mark as a duplicate"
      subtitle={`${candidateName || 'This candidate'} — the candidate is not emailed, and their other application carries on. This cannot be undone.`}
      size="md"
      // Anything typed here is lost on a backdrop click, so Modal asks first.
      dirty={Boolean(originalId || reason.trim())}
      footer={
        <>
          <button
            onClick={onCancel}
            className="rounded-full border border-border px-4 py-2 text-sm font-medium text-foreground hover:bg-accent"
          >
            Cancel
          </button>
          <button
            onClick={submit}
            disabled={blocked}
            className="rounded-full bg-red-600 px-4 py-2 text-sm font-medium text-white hover:bg-red-700 disabled:cursor-not-allowed disabled:opacity-50"
          >
            {saving ? 'Marking…' : 'Mark as duplicate'}
          </button>
        </>
      }
    >
      <div>
        <label htmlFor="duplicate-of" className="block text-sm font-medium text-foreground">
          Duplicate of<span className="ml-1 text-red-500">*</span>
        </label>
        {loading ? (
          <p className="mt-1.5 text-sm text-muted-foreground">Loading their other applications…</p>
        ) : others.length === 0 ? (
          <p className="mt-1.5 text-sm text-muted-foreground">
            This candidate has no other applications, so there is nothing for this one to duplicate.
          </p>
        ) : (
          <select
            id="duplicate-of"
            value={originalId}
            onChange={(e) => setOriginalId(e.target.value)}
            required
            className="mt-1.5 w-full rounded-control border border-border bg-card px-3 py-2 text-sm text-foreground outline-none focus:border-primary focus:ring-2 focus:ring-primary/20"
          >
            <option value="">Choose the application this one duplicates…</option>
            {others.map((other) => (
              <option key={other.id} value={other.id}>
                {other.jobTitle || 'Untitled role'}
                {other.statusDisplayName ? ` — ${other.statusDisplayName}` : ''}
                {other.submittedAt
                  ? ` (${new Date(other.submittedAt).toLocaleDateString('en-ZA')})`
                  : ''}
              </option>
            ))}
          </select>
        )}
      </div>

      <div className="mt-4">
        <label htmlFor="duplicate-reason" className="block text-sm font-medium text-foreground">
          Reason<span className="ml-1 text-red-500">*</span>
        </label>
        {/*
          The link says which application; the reason says why this copy and not that one. Both,
          because register #126 requires a reason on every ending and the link is not one.
        */}
        <textarea
          id="duplicate-reason"
          value={reason}
          onChange={(e) => setReason(e.target.value)}
          rows={3}
          required
          placeholder="e.g. Applied twice to the same post; keeping the earlier submission"
          className="mt-1.5 w-full rounded-control border border-border bg-card px-3 py-2 text-sm text-foreground outline-none focus:border-primary focus:ring-2 focus:ring-primary/20"
        />
      </div>

      {error && (
        <p className="mt-3 rounded-control bg-red-50 px-3 py-2 text-sm text-red-700">{error}</p>
      )}
    </Modal>
  );
}
