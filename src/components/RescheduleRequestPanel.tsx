'use client';

import React, { useCallback, useEffect, useState } from 'react';
import { useAuth } from '@/contexts/AuthContext';
import { useToast } from '@/components/Toast';
import {
  rescheduleRequestService,
  RescheduleRequest,
} from '@/services/rescheduleRequestService';

interface RescheduleRequestPanelProps {
  interviewId: string;
  /** Re-read after a change, so the interview's own state stays in step. */
  onChanged?: () => void;
}

/**
 * Asking for an interview to be moved — register #118.
 *
 * <p>An interviewer cannot reschedule, cancel or postpone: each of those emails the candidate in
 * IDC's name. This is the route they do have. Once a request is open the form is replaced by its
 * status, so they can see it was received and withdraw it if the clash resolves itself —
 * otherwise a request sitting in somebody's queue is indistinguishable, from their side, from one
 * that was never read.
 */
export default function RescheduleRequestPanel({ interviewId, onChanged }: RescheduleRequestPanelProps) {
  const { user, hasPermission } = useAuth();
  const { toast } = useToast();

  const [requests, setRequests] = useState<RescheduleRequest[]>([]);
  const [reason, setReason] = useState('');
  const [proposedAt, setProposedAt] = useState('');
  const [busy, setBusy] = useState(false);

  const load = useCallback(async () => {
    setRequests(await rescheduleRequestService.forInterview(interviewId));
  }, [interviewId]);

  useEffect(() => {
    void load();
  }, [load]);

  if (!hasPermission('request_interview_reschedule')) return null;

  const mineOpen = requests.find((r) => r.status === 'PENDING' && r.requestedBy === user?.id);
  const lastDecided = requests
    .filter((r) => r.requestedBy === user?.id && r.status !== 'PENDING')
    .slice(-1)[0];

  const submit = async () => {
    if (!reason.trim()) {
      toast('Give a reason — a request with none cannot be actioned', 'error');
      return;
    }
    setBusy(true);
    try {
      const saved = await rescheduleRequestService.request(
        interviewId, reason.trim(), proposedAt || undefined);
      if (!saved) {
        toast('Could not raise the request', 'error');
        return;
      }
      toast('Reschedule requested', 'success');
      setReason('');
      setProposedAt('');
      await load();
      onChanged?.();
    } finally {
      setBusy(false);
    }
  };

  const withdraw = async () => {
    if (!mineOpen) return;
    setBusy(true);
    try {
      if (await rescheduleRequestService.withdraw(mineOpen.id)) {
        toast('Request withdrawn', 'success');
        await load();
        onChanged?.();
      } else {
        toast('Could not withdraw the request', 'error');
      }
    } finally {
      setBusy(false);
    }
  };

  if (mineOpen) {
    return (
      <div className="rounded-control border border-border bg-muted/40 p-4 space-y-2">
        <p className="text-[10px] font-semibold uppercase tracking-[0.05em] text-muted-foreground">
          Reschedule requested
        </p>
        <p className="text-sm text-foreground">{mineOpen.reason}</p>
        {mineOpen.proposedAt && (
          <p className="text-xs text-muted-foreground">
            Suggested: {new Date(mineOpen.proposedAt).toLocaleString()}
          </p>
        )}
        <p className="text-xs text-muted-foreground">
          Waiting on a coordinator. They may accept with a different time.
        </p>
        <button
          type="button"
          onClick={withdraw}
          disabled={busy}
          className="text-sm font-medium text-link hover:text-link-hover disabled:opacity-50"
        >
          {busy ? 'Withdrawing…' : 'Withdraw request'}
        </button>
      </div>
    );
  }

  return (
    <div className="rounded-control border border-border bg-muted/40 p-4 space-y-3">
      <div>
        <p className="text-[10px] font-semibold uppercase tracking-[0.05em] text-muted-foreground">
          Need this moved?
        </p>
        <p className="text-xs text-muted-foreground mt-0.5">
          Interviews are moved by a coordinator, since the candidate is told. Ask here.
        </p>
      </div>

      {lastDecided && (
        <p className="text-xs text-muted-foreground">
          Your last request was {lastDecided.status.toLowerCase()}
          {lastDecided.decisionNote ? `: ${lastDecided.decisionNote}` : '.'}
        </p>
      )}

      <textarea
        value={reason}
        onChange={(e) => setReason(e.target.value)}
        rows={2}
        className="w-full p-2 text-sm border border-border rounded-control bg-card"
        placeholder="Why it needs to move — e.g. clashes with another panel"
      />
      <div className="flex flex-wrap items-center gap-2">
        <label className="text-xs text-muted-foreground">
          Suggested time (optional)
          <input
            type="datetime-local"
            value={proposedAt}
            onChange={(e) => setProposedAt(e.target.value)}
            className="ml-2 p-1.5 text-sm border border-border rounded-control bg-card"
          />
        </label>
        <button
          type="button"
          onClick={submit}
          disabled={busy || !reason.trim()}
          className="ml-auto btn-secondary disabled:opacity-50"
        >
          {busy ? 'Requesting…' : 'Request reschedule'}
        </button>
      </div>
    </div>
  );
}
