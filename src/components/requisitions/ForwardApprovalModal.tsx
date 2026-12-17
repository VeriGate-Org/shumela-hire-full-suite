'use client';

import React, { useEffect, useState } from 'react';
import Modal from '@/components/Modal';
import { useToast } from '@/components/Toast';
import { requisitionService } from '@/services/requisitionService';
import { EligibleApprover } from '@/types/workflow';

interface ForwardApprovalModalProps {
  open: boolean;
  onClose: () => void;
  requisitionId: string;
  onForwarded: (newApproverId: string, comment?: string) => Promise<void>;
}

/**
 * Picks who to hand the requisition's current pending approval stage to — register item #41.
 * The candidate list is exactly who {@code eligibleApprovers} says holds the required role; there
 * is no free-text entry, since a forward to someone who cannot act on it would just recreate the
 * stall this feature exists to relieve.
 */
export default function ForwardApprovalModal({
  open,
  onClose,
  requisitionId,
  onForwarded,
}: ForwardApprovalModalProps) {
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
    requisitionService
      .getEligibleApprovers(requisitionId)
      .then(setApprovers)
      .finally(() => setLoading(false));
  }, [open, requisitionId]);

  const handleForward = async () => {
    if (!selectedId) {
      toast('Choose who to forward this to', 'info');
      return;
    }
    setSubmitting(true);
    try {
      await onForwarded(selectedId, comment || undefined);
      onClose();
    } finally {
      setSubmitting(false);
    }
  };

  return (
    <Modal
      open={open}
      onClose={onClose}
      title="Forward approval"
      subtitle="Assign the pending stage to a specific approver, instead of leaving it with everyone who holds the role"
      size="sm"
      footer={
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
            onClick={handleForward}
            disabled={submitting || loading || !selectedId}
            className="px-4 py-2 text-sm rounded-control font-medium bg-primary text-primary-foreground hover:opacity-90 disabled:opacity-50 disabled:cursor-not-allowed"
          >
            {submitting ? 'Forwarding...' : 'Forward'}
          </button>
        </>
      }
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
                  name="forward-approver"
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
