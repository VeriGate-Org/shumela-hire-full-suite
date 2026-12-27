'use client';

import React, { useEffect, useState } from 'react';
import Modal from '@/components/Modal';
import { useToast } from '@/components/Toast';
import { apiFetch } from '@/lib/api-fetch';
import { EligibleApprover } from '@/types/workflow';

interface SignOffReassignModalProps {
  open: boolean;
  onClose: () => void;
  requisitionId: string;
  /** The stage label shown in the modal copy, e.g. "Supported by". */
  stageLabel: string;
  onReassigned: (newAssigneeId: string, comment?: string) => Promise<void>;
}

/**
 * Picks who to hand the sign-off chain's current pending stage to — register #125, mirroring
 * {@code ForwardApprovalModal}'s own pattern exactly: the candidate list is exactly who {@code
 * eligibleApprovers} says holds the stage's required role, no free-text entry.
 */
export default function SignOffReassignModal({
  open,
  onClose,
  requisitionId,
  stageLabel,
  onReassigned,
}: SignOffReassignModalProps) {
  const { toast } = useToast();
  const [approvers, setApprovers] = useState<EligibleApprover[]>([]);
  const [loading, setLoading] = useState(false);
  const [selectedId, setSelectedId] = useState('');
  const [comment, setComment] = useState('');
  const [submitting, setSubmitting] = useState(false);

  useEffect(() => {
    if (!open) return;
    setSelectedId('');
    setComment('');
    setLoading(true);
    apiFetch(`/api/requisitions/${requisitionId}/sign-off/eligible-approvers`)
      .then((response) => (response.ok ? response.json() : []))
      .then(setApprovers)
      .catch(() => setApprovers([]))
      .finally(() => setLoading(false));
  }, [open, requisitionId]);

  const handleReassign = async () => {
    if (!selectedId) {
      toast('Choose who to reassign this to', 'info');
      return;
    }
    setSubmitting(true);
    try {
      await onReassigned(selectedId, comment || undefined);
      onClose();
    } finally {
      setSubmitting(false);
    }
  };

  return (
    <Modal
      open={open}
      onClose={onClose}
      title="Reassign sign-off"
      subtitle={`Assign "${stageLabel}" to a specific person, instead of leaving it open to everyone who holds the role`}
      size="sm"
      footer={(
        <>
          <button
            type="button"
            onClick={onClose}
            disabled={submitting}
            className="px-4 py-2 text-sm text-foreground bg-muted hover:bg-accent rounded-control transition-colors"
          >
            Cancel
          </button>
          <button
            type="button"
            onClick={handleReassign}
            disabled={submitting || loading || !selectedId}
            className="px-4 py-2 text-sm rounded-control font-medium bg-primary text-primary-foreground hover:opacity-90 disabled:opacity-50 disabled:cursor-not-allowed"
          >
            {submitting ? 'Reassigning...' : 'Reassign'}
          </button>
        </>
      )}
    >
      {loading ? (
        <p className="text-sm text-muted-foreground">Loading eligible approvers…</p>
      ) : approvers.length === 0 ? (
        <p className="text-sm text-muted-foreground">
          No one currently holds the role this stage requires.
        </p>
      ) : (
        <div className="space-y-3">
          <div className="space-y-1.5">
            {approvers.map((approver) => (
              <label
                key={approver.id}
                className="flex items-center gap-2 px-3 py-2 border border-border rounded-control cursor-pointer hover:bg-muted/40"
              >
                <input
                  type="radio"
                  name="signoff-reassign-approver"
                  value={approver.id}
                  checked={selectedId === approver.id}
                  onChange={() => setSelectedId(approver.id)}
                />
                <span className="text-sm text-foreground">{approver.name || approver.id}</span>
              </label>
            ))}
          </div>
          <textarea
            value={comment}
            onChange={(e) => setComment(e.target.value)}
            placeholder="Optional note for the new approver…"
            className="w-full px-3 py-2 border border-border rounded-control text-sm focus:outline-none focus:ring-2 focus:ring-ring/40 focus:border-ring"
            rows={3}
          />
        </div>
      )}
    </Modal>
  );
}
