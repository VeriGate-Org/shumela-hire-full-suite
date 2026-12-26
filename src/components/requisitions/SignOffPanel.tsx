'use client';

import React, { useCallback, useEffect, useState } from 'react';
import { useAuth } from '@/contexts/AuthContext';
import Modal from '@/components/Modal';
import { useToast } from '@/components/Toast';
import { apiFetch, refusalMessage } from '@/lib/api-fetch';
import {
  SignOffAction,
  SignOffStage,
  SignOffStateResponse,
  SIGNOFF_ACTION_LABELS,
  SIGNOFF_STAGE_ACTION,
  SIGNOFF_STAGE_LABELS,
  SIGNOFF_STAGE_ROLE,
} from '@/types/signOff';

interface SignOffPanelProps {
  requisitionId: string;
  /** Whether a preferred candidate has been marked yet — sign-off cannot start without one. */
  hasPreferredCandidate: boolean;
}

const START_ROLES = ['ADMIN', 'HR_MANAGER', 'RECRUITER'];

function formatTimestamp(value: string): string {
  return new Date(value).toLocaleString();
}

/**
 * The formal RECOMMENDED BY / SUPPORTED BY / APPROVED BY sign-off chain on a requisition's
 * preferred candidate — register #122, mirroring the real IDC appointment memo's sign-off block.
 * Fetches its own state (same separation {@code PreferredCandidateBanner} and the comparison
 * screen already keep between comparison data and requisition data).
 */
export default function SignOffPanel({ requisitionId, hasPreferredCandidate }: SignOffPanelProps) {
  const { user } = useAuth();
  const { toast } = useToast();

  const [state, setState] = useState<SignOffStateResponse | null>(null);
  const [loading, setLoading] = useState(true);
  const [starting, setStarting] = useState(false);
  const [deciding, setDeciding] = useState(false);
  const [rejectOpen, setRejectOpen] = useState(false);
  const [rejectComment, setRejectComment] = useState('');

  const fetchState = useCallback(async () => {
    try {
      setLoading(true);
      const response = await apiFetch(`/api/requisitions/${requisitionId}/sign-off`);
      if (!response.ok) throw new Error(await refusalMessage(response));
      setState(await response.json());
    } catch {
      setState(null);
    } finally {
      setLoading(false);
    }
  }, [requisitionId]);

  useEffect(() => {
    if (requisitionId) fetchState();
  }, [requisitionId, fetchState]);

  const startSignOff = async () => {
    try {
      setStarting(true);
      const response = await apiFetch(`/api/requisitions/${requisitionId}/sign-off/start`, { method: 'POST' });
      if (!response.ok) throw new Error(await refusalMessage(response));
      toast('Sign-off started', 'success');
      await fetchState();
    } catch (err) {
      toast(err instanceof Error ? err.message : 'Could not start sign-off', 'error');
    } finally {
      setStarting(false);
    }
  };

  const decide = async (action: SignOffAction, comment?: string) => {
    try {
      setDeciding(true);
      const response = await apiFetch(`/api/requisitions/${requisitionId}/sign-off/decide`, {
        method: 'POST',
        body: JSON.stringify({ action, comment: comment ?? null }),
      });
      if (!response.ok) throw new Error(await refusalMessage(response));
      toast(`${SIGNOFF_ACTION_LABELS[action]}ed`, 'success');
      setRejectOpen(false);
      setRejectComment('');
      await fetchState();
    } catch (err) {
      toast(err instanceof Error ? err.message : 'Could not record the decision', 'error');
    } finally {
      setDeciding(false);
    }
  };

  if (loading) {
    return <div className="enterprise-card px-4 py-3 mb-4 text-sm text-muted-foreground">Loading sign-off…</div>;
  }
  if (!state) return null;

  const currentStage: SignOffStage | null = state.stage;
  const userMayActAtCurrentStage =
    currentStage !== null && !!user && (user.role === 'ADMIN' || user.role === SIGNOFF_STAGE_ROLE[currentStage]);
  const userMayStart = !!user && START_ROLES.includes(user.role);

  return (
    <div className="enterprise-card px-4 py-3 mb-4 text-sm">
      <div className="flex items-start justify-between gap-4">
        <p className="font-semibold text-foreground">Sign-off</p>
        {state.status === 'NOT_STARTED' && (
          <span className="text-muted-foreground">Not started</span>
        )}
        {state.status === 'APPROVED' && (
          <span className="font-medium text-success-on-tint">Fully approved</span>
        )}
        {state.status === 'REJECTED' && (
          <span className="font-medium text-destructive">Rejected</span>
        )}
        {state.status === 'PENDING' && currentStage && (
          <span className="font-medium text-foreground">
            Awaiting {SIGNOFF_STAGE_LABELS[currentStage]}
          </span>
        )}
      </div>

      {state.psychometricWarning && (
        <div className="mt-2 enterprise-card bg-warning-bg border border-warning text-warning-on-tint text-sm px-3 py-2">
          This requisition requires a completed psychometric assessment, and the preferred candidate
          doesn&apos;t have a scored one on file yet. This doesn&apos;t block sign-off, but review it before deciding.
        </div>
      )}
      {state.psychometricEvidence && (
        <div className="mt-2 text-sm text-muted-foreground">
          Psychometric assessment: {state.psychometricEvidence.score ?? '—'} / 5
          {state.psychometricEvidence.recommendation ? ` — ${state.psychometricEvidence.recommendation}` : ''}
        </div>
      )}

      {(state.history ?? []).length > 0 && (
        <ul className="mt-3 space-y-2">
          {state.history.map((entry, idx) => (
            <li key={idx} className="text-sm">
              <span className="font-medium text-foreground">
                {SIGNOFF_ACTION_LABELS[entry.action]} at {SIGNOFF_STAGE_LABELS[entry.stage]}
              </span>
              {' — '}
              <span className="text-muted-foreground">
                {entry.actorName ?? 'Unknown'} on {formatTimestamp(entry.timestamp)}
              </span>
              {entry.comment && <p className="mt-0.5 text-muted-foreground">{entry.comment}</p>}
            </li>
          ))}
        </ul>
      )}

      {(state.status === 'NOT_STARTED' || state.status === 'REJECTED') && userMayStart && (
        <button
          type="button"
          onClick={startSignOff}
          disabled={starting || !hasPreferredCandidate}
          className="mt-3 px-3 py-1.5 text-sm font-medium bg-primary text-primary-foreground rounded-md disabled:opacity-50"
          title={!hasPreferredCandidate ? 'Mark a preferred candidate before starting sign-off' : undefined}
        >
          {starting ? 'Starting…' : 'Start sign-off'}
        </button>
      )}

      {state.status === 'PENDING' && currentStage && userMayActAtCurrentStage && (
        <div className="mt-3 flex items-center gap-2">
          <button
            type="button"
            onClick={() => decide(SIGNOFF_STAGE_ACTION[currentStage])}
            disabled={deciding}
            className="px-3 py-1.5 text-sm font-medium bg-primary text-primary-foreground rounded-md disabled:opacity-50"
          >
            {SIGNOFF_ACTION_LABELS[SIGNOFF_STAGE_ACTION[currentStage]]}
          </button>
          <button
            type="button"
            onClick={() => setRejectOpen(true)}
            disabled={deciding}
            className="px-3 py-1.5 text-sm font-medium text-destructive hover:underline disabled:opacity-50"
          >
            Reject
          </button>
        </div>
      )}

      <Modal
        open={rejectOpen}
        onClose={() => setRejectOpen(false)}
        title="Reject sign-off"
        dirty={rejectComment.trim().length > 0}
        footer={(
          <>
            <button
              type="button"
              onClick={() => setRejectOpen(false)}
              className="px-4 py-2 text-sm font-medium text-muted-foreground hover:text-foreground"
            >
              Cancel
            </button>
            <button
              type="button"
              onClick={() => decide('REJECT', rejectComment.trim())}
              disabled={deciding || !rejectComment.trim()}
              className="px-4 py-2 text-sm font-medium bg-destructive text-destructive-foreground rounded-md disabled:opacity-50"
            >
              {deciding ? 'Rejecting…' : 'Confirm reject'}
            </button>
          </>
        )}
      >
        <label htmlFor="signoff-reject-comment" className="block text-sm font-medium text-foreground mb-2">
          Why is this being rejected?
        </label>
        <textarea
          id="signoff-reject-comment"
          value={rejectComment}
          onChange={(e) => setRejectComment(e.target.value)}
          rows={4}
          className="w-full rounded-md border border-border bg-background px-3 py-2 text-sm"
          placeholder="e.g. Salary recommendation exceeds the approved band."
        />
      </Modal>
    </div>
  );
}
