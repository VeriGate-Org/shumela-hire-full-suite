'use client';

import React, { useEffect, useState } from 'react';
import Modal from '@/components/Modal';
import { useToast } from '@/components/Toast';
import { apiFetchJson } from '@/lib/api-fetch';

interface Agency {
  id: string;
  agencyName: string;
  status: string;
}

interface RequestAgencySourcingModalProps {
  open: boolean;
  onClose: () => void;
  jobPostingId: string;
  requestedBy?: string;
  onRequested: () => void;
}

/**
 * Register #43 — the "selectable after other sourcing channels are exhausted" moment the
 * TalentLink walkthrough described: a recruiter picks an approved agency from the panel and asks
 * it to source for this specific role, reached from the posting itself rather than only from the
 * standalone /agencies admin screen. Candidates the agency sends back still arrive as ordinary
 * submissions, logged by staff the way they always have been.
 */
export default function RequestAgencySourcingModal({
  open,
  onClose,
  jobPostingId,
  requestedBy,
  onRequested,
}: RequestAgencySourcingModalProps) {
  const { toast } = useToast();
  const [agencies, setAgencies] = useState<Agency[]>([]);
  const [loading, setLoading] = useState(false);
  const [agencyId, setAgencyId] = useState('');
  const [message, setMessage] = useState('');
  const [submitting, setSubmitting] = useState(false);

  useEffect(() => {
    if (!open) return;
    setAgencyId('');
    setMessage('');
    setLoading(true);
    apiFetchJson<Agency[] | { content: Agency[] }>('/api/agencies')
      .then((data) => {
        const list = Array.isArray(data) ? data : data.content;
        setAgencies(list.filter((agency) => agency.status === 'APPROVED'));
      })
      .catch(() => setAgencies([]))
      .finally(() => setLoading(false));
  }, [open]);

  const handleSend = async () => {
    if (!agencyId) {
      toast('Choose which agency to ask', 'info');
      return;
    }
    setSubmitting(true);
    try {
      await apiFetchJson(`/api/agencies/${agencyId}/sourcing-requests`, {
        method: 'POST',
        body: JSON.stringify({ jobPostingId, requestedBy, message: message || undefined }),
      });
      toast('Sourcing request sent', 'success');
      onRequested();
      onClose();
    } catch {
      toast('Could not send the sourcing request', 'error');
    } finally {
      setSubmitting(false);
    }
  };

  return (
    <Modal
      open={open}
      onClose={onClose}
      title="Request agency sourcing"
      subtitle="Ask a specific agency from the panel to source candidates for this role"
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
            onClick={() => void handleSend()}
            disabled={submitting || loading || !agencyId}
            className="px-4 py-2 text-sm rounded-control font-medium bg-primary text-primary-foreground hover:opacity-90 disabled:opacity-50 disabled:cursor-not-allowed"
          >
            {submitting ? 'Sending…' : 'Send request'}
          </button>
        </>
      }
    >
      {loading ? (
        <p className="text-sm text-muted-foreground">Loading approved agencies…</p>
      ) : agencies.length === 0 ? (
        <p className="text-sm text-muted-foreground">
          No approved agencies are available on the panel yet.
        </p>
      ) : (
        <div className="space-y-3">
          <div className="space-y-1.5">
            {agencies.map((agency) => (
              <label
                key={agency.id}
                className="flex items-center gap-2 px-3 py-2 border border-border rounded-control cursor-pointer hover:bg-muted/40"
              >
                <input
                  type="radio"
                  name="sourcing-agency"
                  value={agency.id}
                  checked={agencyId === agency.id}
                  onChange={() => setAgencyId(agency.id)}
                />
                <span className="text-sm text-foreground">{agency.agencyName}</span>
              </label>
            ))}
          </div>
          <textarea
            value={message}
            onChange={(e) => setMessage(e.target.value)}
            placeholder="What are you looking for, deadline, etc. (optional)…"
            className="w-full px-3 py-2 border border-border rounded-control text-sm focus:outline-none focus:ring-2 focus:ring-ring/40 focus:border-ring"
            rows={3}
          />
        </div>
      )}
    </Modal>
  );
}
