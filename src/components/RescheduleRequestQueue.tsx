'use client';

import React, { useCallback, useEffect, useState } from 'react';
import { useAuth } from '@/contexts/AuthContext';
import { useToast } from '@/components/Toast';
import DecisionBar, { PrimaryAction } from '@/components/record/DecisionBar';
import Modal from '@/components/Modal';
import {
  rescheduleRequestService,
  RescheduleRequest,
} from '@/services/rescheduleRequestService';

/**
 * The coordinator side of register #118.
 *
 * <p>Surfaced as a DecisionBar when something is pending, the same shape chase-write-ups uses,
 * rather than a permanent nav entry: a queue that is empty most weeks should not occupy
 * navigation all of them. Accepting needs a time, declining needs a note — "no" on its own sends
 * the interviewer back to the same clash with nothing to act on.
 */
export default function RescheduleRequestQueue({ onActioned }: { onActioned?: () => void }) {
  const { hasPermission } = useAuth();
  const { toast } = useToast();

  const [pending, setPending] = useState<RescheduleRequest[]>([]);
  const [open, setOpen] = useState(false);
  const [busyId, setBusyId] = useState<string | null>(null);
  const [newTimes, setNewTimes] = useState<Record<string, string>>({});
  const [notes, setNotes] = useState<Record<string, string>>({});

  const canAction = hasPermission('action_interview_reschedule');

  const load = useCallback(async () => {
    if (!canAction) return;
    setPending(await rescheduleRequestService.pending());
  }, [canAction]);

  useEffect(() => {
    void load();
  }, [load]);

  if (!canAction || pending.length === 0) return null;

  const refresh = async () => {
    await load();
    onActioned?.();
  };

  const accept = async (request: RescheduleRequest) => {
    const when = newTimes[request.id] || request.proposedAt?.slice(0, 16) || '';
    if (!when) {
      toast('Pick the new time before accepting', 'error');
      return;
    }
    setBusyId(request.id);
    try {
      if (await rescheduleRequestService.accept(request.id, when)) {
        toast('Interview moved and the request closed', 'success');
        await refresh();
      } else {
        // The move runs the same validation as any reschedule — business hours, availability.
        toast('Could not move the interview to that time', 'error');
      }
    } finally {
      setBusyId(null);
    }
  };

  const decline = async (request: RescheduleRequest) => {
    const note = (notes[request.id] || '').trim();
    if (!note) {
      toast('Say why — the requester needs something to act on', 'error');
      return;
    }
    setBusyId(request.id);
    try {
      if (await rescheduleRequestService.decline(request.id, note)) {
        toast('Request declined', 'success');
        await refresh();
      } else {
        toast('Could not decline the request', 'error');
      }
    } finally {
      setBusyId(null);
    }
  };

  return (
    <>
      <DecisionBar
        ask={`${pending.length} reschedule ${pending.length === 1 ? 'request is' : 'requests are'} waiting on you.`}
        why="A panelist cannot move an interview themselves, because the candidate is told when it moves."
      >
        <PrimaryAction onClick={() => setOpen(true)}>Review requests</PrimaryAction>
      </DecisionBar>

      <Modal open={open} onClose={() => setOpen(false)} title="Reschedule requests">
        <div className="space-y-3 max-h-[60vh] overflow-y-auto">
          {pending.map((request) => (
            <div key={request.id} className="border border-border rounded-control p-3 space-y-2">
              <p className="text-sm text-foreground">{request.reason}</p>
              <p className="text-xs text-muted-foreground">
                {request.proposedAt
                  ? `Suggested: ${new Date(request.proposedAt).toLocaleString()}`
                  : 'No time suggested'}
              </p>

              <div className="flex flex-wrap items-center gap-2">
                <input
                  type="datetime-local"
                  value={newTimes[request.id] ?? request.proposedAt?.slice(0, 16) ?? ''}
                  onChange={(e) => setNewTimes((p) => ({ ...p, [request.id]: e.target.value }))}
                  className="p-1.5 text-sm border border-border rounded-control bg-card"
                />
                <button
                  type="button"
                  onClick={() => accept(request)}
                  disabled={busyId === request.id}
                  className="btn-cta disabled:opacity-50"
                >
                  {busyId === request.id ? 'Working…' : 'Accept & move'}
                </button>
              </div>

              <div className="flex flex-wrap items-center gap-2">
                <input
                  type="text"
                  value={notes[request.id] ?? ''}
                  onChange={(e) => setNotes((p) => ({ ...p, [request.id]: e.target.value }))}
                  placeholder="Reason for declining"
                  className="flex-1 min-w-[200px] p-1.5 text-sm border border-border rounded-control bg-card"
                />
                <button
                  type="button"
                  onClick={() => decline(request)}
                  disabled={busyId === request.id}
                  className="px-4 py-1.5 text-sm border border-border rounded-control hover:bg-accent disabled:opacity-50"
                >
                  Decline
                </button>
              </div>
            </div>
          ))}
        </div>
      </Modal>
    </>
  );
}
