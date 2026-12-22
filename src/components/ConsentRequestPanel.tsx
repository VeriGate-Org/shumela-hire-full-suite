'use client';

import { useAuth } from '@/contexts/AuthContext';
import { isHrAdministrator } from '@/config/permissions';
import React, { useState, useEffect, useCallback } from 'react';
import { consentRequestService, ConsentRequest, ConsentType } from '@/services/consentRequestService';
import { eSignatureService } from '@/services/eSignatureService';
import StatusPill from '@/components/StatusPill';
import {
  DocumentTextIcon,
  PaperAirplaneIcon,
  ArrowDownTrayIcon,
  PlusIcon,
  CheckCircleIcon,
} from '@heroicons/react/24/outline';

interface ConsentRequestPanelProps {
  applicationId: string;
  candidateEmail?: string;
  candidateName?: string;
  readOnly?: boolean;
}

const CONSENT_TYPE_LABELS: Record<ConsentType, string> = {
  IDC_RECRUITMENT: 'IDC Recruitment Consent',
  PSYCHOMETRIC_ASSESSMENT: 'Psychometric Assessment Consent',
  DOTS_BACKGROUND_CHECK: 'DOTS Background Check Consent',
};

export default function ConsentRequestPanel({
  applicationId,
  candidateEmail,
  candidateName,
  readOnly = false,
}: ConsentRequestPanelProps) {
  const [consents, setConsents] = useState<ConsentRequest[]>([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const [actionLoading, setActionLoading] = useState<string | null>(null);
  const [eSignSimulated, setESignSimulated] = useState(false);
  const { user } = useAuth();

  const [showRequestForm, setShowRequestForm] = useState(false);
  const [newConsentType, setNewConsentType] = useState<ConsentType>('IDC_RECRUITMENT');
  const [newAssessmentType, setNewAssessmentType] = useState('');
  const [handleManually, setHandleManually] = useState(false);
  const [manualReason, setManualReason] = useState('');

  const load = useCallback(async () => {
    setLoading(true);
    setError(null);
    try {
      const [list, provider] = await Promise.all([
        consentRequestService.getConsentsForApplication(applicationId),
        eSignatureService.getProvider().catch(() => ({ provider: 'local', simulated: true })),
      ]);
      setConsents(list);
      setESignSimulated(provider.simulated);
    } catch (err: any) {
      setError(err.message || 'Failed to load consent requests');
    } finally {
      setLoading(false);
    }
  }, [applicationId]);

  useEffect(() => {
    load();
  }, [load]);

  const handleCreate = async () => {
    setActionLoading('create');
    setError(null);
    try {
      const created = await consentRequestService.requestConsent(applicationId, {
        consentType: newConsentType,
        assessmentType: newConsentType === 'PSYCHOMETRIC_ASSESSMENT' ? newAssessmentType || undefined : undefined,
      });
      if (handleManually) {
        if (!manualReason.trim()) {
          setError('A reason is required to flag a consent request for manual handling');
          setActionLoading(null);
          return;
        }
        await consentRequestService.flagForManualHandling(created.id, manualReason);
      }
      setShowRequestForm(false);
      setNewAssessmentType('');
      setHandleManually(false);
      setManualReason('');
      await load();
    } catch (err: any) {
      setError(err.message || 'Failed to request consent form');
    } finally {
      setActionLoading(null);
    }
  };

  const handleSend = async (consent: ConsentRequest) => {
    setActionLoading(`send-${consent.id}`);
    setError(null);
    try {
      await consentRequestService.sendForSignature(
        consent.id,
        candidateEmail || consent.candidateEmail || '',
        candidateName || consent.candidateName || '',
      );
      await load();
    } catch (err: any) {
      setError(err.message || 'Failed to send for signature');
    } finally {
      setActionLoading(null);
    }
  };

  const handleSimulateSign = async (consent: ConsentRequest) => {
    if (!consent.eSignatureEnvelopeId) return;
    setActionLoading(`simulate-${consent.id}`);
    setError(null);
    try {
      await eSignatureService.simulateSign(consent.eSignatureEnvelopeId);
      await load();
    } catch (err: any) {
      setError(err.message || 'Failed to simulate signature');
    } finally {
      setActionLoading(null);
    }
  };

  const handleDownload = async (consent: ConsentRequest) => {
    try {
      await consentRequestService.downloadSignedDocument(consent.id);
    } catch (err: any) {
      setError(err.message || 'Failed to download signed document');
    }
  };

  const handleMarkCompleted = async (consent: ConsentRequest) => {
    setActionLoading(`complete-${consent.id}`);
    setError(null);
    try {
      await consentRequestService.recordManualCompletion(consent.id);
      await load();
    } catch (err: any) {
      setError(err.message || 'Failed to record manual completion');
    } finally {
      setActionLoading(null);
    }
  };

  return (
    <div className="border border-border rounded-control">
      <div className="flex items-center justify-between px-5 py-4 border-b border-border bg-card">
        <div className="flex items-center gap-3">
          <DocumentTextIcon className="w-5 h-5 text-muted-foreground" />
          <span className="text-sm font-semibold text-foreground">Consent Forms</span>
        </div>
        {!readOnly && !showRequestForm && (
          <button
            onClick={() => setShowRequestForm(true)}
            className="inline-flex items-center gap-1.5 px-3 py-1.5 bg-cta text-cta-foreground text-xs font-medium rounded-full hover:opacity-90 transition-opacity"
          >
            <PlusIcon className="w-3.5 h-3.5" />
            Request Consent Form
          </button>
        )}
      </div>

      {error && (
        <div className="px-5 py-3 bg-red-50 border-b border-red-200 text-red-700 text-sm">
          {error}
        </div>
      )}

      {showRequestForm && (
        <div className="px-5 py-4 border-b border-border space-y-3">
          <div>
            <label className="block text-xs font-medium text-muted-foreground mb-1">Consent type</label>
            <select
              value={newConsentType}
              onChange={(e) => setNewConsentType(e.target.value as ConsentType)}
              className="w-full px-3 py-2 border border-border rounded-control text-sm"
            >
              {Object.entries(CONSENT_TYPE_LABELS).map(([value, label]) => (
                <option key={value} value={value}>{label}</option>
              ))}
            </select>
          </div>
          {newConsentType === 'PSYCHOMETRIC_ASSESSMENT' && (
            <div>
              <label className="block text-xs font-medium text-muted-foreground mb-1">Assessment</label>
              <input
                type="text"
                value={newAssessmentType}
                onChange={(e) => setNewAssessmentType(e.target.value)}
                placeholder="e.g. SHL Verify"
                className="w-full px-3 py-2 border border-border rounded-control text-sm"
              />
            </div>
          )}
          <label className="flex items-center gap-2 text-sm">
            <input
              type="checkbox"
              checked={handleManually}
              onChange={(e) => setHandleManually(e.target.checked)}
            />
            Handle manually (wet signature)
          </label>
          {handleManually && (
            <div>
              <label className="block text-xs font-medium text-muted-foreground mb-1">Reason</label>
              <textarea
                value={manualReason}
                onChange={(e) => setManualReason(e.target.value)}
                placeholder="e.g. UKZN requires a wet signature"
                rows={2}
                className="w-full px-3 py-2 border border-border rounded-control text-sm"
              />
            </div>
          )}
          <div className="flex gap-2">
            <button
              onClick={handleCreate}
              disabled={actionLoading !== null}
              className="px-3 py-1.5 bg-cta text-cta-foreground text-xs font-medium rounded-full hover:opacity-90 disabled:opacity-50 transition-opacity"
            >
              {actionLoading === 'create' ? 'Requesting...' : 'Request'}
            </button>
            <button
              onClick={() => setShowRequestForm(false)}
              className="px-3 py-1.5 border border-border text-foreground text-xs font-medium rounded-full hover:bg-gray-50 transition-colors"
            >
              Cancel
            </button>
          </div>
        </div>
      )}

      <div className="px-5 py-4">
        {loading ? (
          <p className="text-sm text-muted-foreground">Loading...</p>
        ) : consents.length === 0 ? (
          <p className="text-sm text-muted-foreground">No consent forms requested for this application yet.</p>
        ) : (
          <div className="space-y-3">
            {consents.map((consent) => {
              const canSend = !consent.handledManually && consent.status === 'PENDING_SEND';
              const isSigned = consent.status === 'SIGNED';
              const isAwaitingManual = consent.status === 'AWAITING_MANUAL';

              return (
                <div key={consent.id} className="flex items-center justify-between text-sm border border-border rounded-control px-3 py-2">
                  <div>
                    <span className="font-medium text-foreground">{CONSENT_TYPE_LABELS[consent.consentType]}</span>
                    {consent.assessmentType && (
                      <span className="ml-2 text-xs text-muted-foreground">({consent.assessmentType})</span>
                    )}
                    {consent.manualHandlingReason && (
                      <p className="text-xs text-muted-foreground mt-0.5">{consent.manualHandlingReason}</p>
                    )}
                  </div>
                  <div className="flex items-center gap-2">
                    <StatusPill value={consent.status} domain="consentRequestStatus" size="sm" />
                    {!readOnly && canSend && (
                      <button
                        onClick={() => handleSend(consent)}
                        disabled={actionLoading !== null}
                        className="inline-flex items-center gap-1 px-2.5 py-1 bg-cta text-cta-foreground text-xs font-medium rounded-full hover:opacity-90 disabled:opacity-50 transition-opacity"
                      >
                        <PaperAirplaneIcon className="w-3 h-3" />
                        {actionLoading === `send-${consent.id}` ? 'Sending...' : 'Send for Signature'}
                      </button>
                    )}
                    {!readOnly && !isHrAdministrator(user?.role) && eSignSimulated && consent.status === 'SENT' && (
                      <button
                        onClick={() => handleSimulateSign(consent)}
                        disabled={actionLoading !== null}
                        className="inline-flex items-center gap-1 px-2.5 py-1 border border-border text-foreground text-xs font-medium rounded-full hover:bg-gray-50 disabled:opacity-50 transition-colors"
                      >
                        {actionLoading === `simulate-${consent.id}` ? 'Simulating...' : 'Simulate Sign'}
                      </button>
                    )}
                    {isSigned && (
                      <button
                        onClick={() => handleDownload(consent)}
                        className="inline-flex items-center gap-1 px-2.5 py-1 border border-border text-foreground text-xs font-medium rounded-full hover:bg-gray-50 transition-colors"
                      >
                        <ArrowDownTrayIcon className="w-3 h-3" />
                        Download
                      </button>
                    )}
                    {!readOnly && isAwaitingManual && (
                      <button
                        onClick={() => handleMarkCompleted(consent)}
                        disabled={actionLoading !== null}
                        className="inline-flex items-center gap-1 px-2.5 py-1 border border-border text-foreground text-xs font-medium rounded-full hover:bg-gray-50 disabled:opacity-50 transition-colors"
                      >
                        <CheckCircleIcon className="w-3 h-3" />
                        {actionLoading === `complete-${consent.id}` ? 'Saving...' : 'Mark Completed'}
                      </button>
                    )}
                  </div>
                </div>
              );
            })}
          </div>
        )}
      </div>
    </div>
  );
}
