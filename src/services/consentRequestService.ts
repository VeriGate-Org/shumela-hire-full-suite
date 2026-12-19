import { apiFetch, refusalMessage } from '@/lib/api-fetch';

export type ConsentType = 'IDC_RECRUITMENT' | 'PSYCHOMETRIC_ASSESSMENT' | 'DOTS_BACKGROUND_CHECK';

export type ConsentRequestStatus =
  | 'PENDING_SEND'
  | 'SENT'
  | 'SIGNED'
  | 'DECLINED'
  | 'VOIDED'
  | 'EXPIRED'
  | 'AWAITING_MANUAL'
  | 'MANUALLY_COMPLETED';

export interface ConsentRequest {
  id: string;
  consentType: ConsentType;
  candidateName?: string;
  candidateEmail?: string;
  assessmentType?: string;
  status: ConsentRequestStatus;
  requestedBy?: string;
  requestedAt?: string;
  eSignatureEnvelopeId?: string;
  eSignatureProvider?: string;
  eSignatureStatus?: string;
  eSignatureSentAt?: string;
  eSignatureCompletedAt?: string;
  eSignatureSignerEmail?: string;
  handledManually?: boolean;
  manualHandlingReason?: string;
  manuallyCompletedBy?: string;
  manuallyCompletedAt?: string;
  manualCompletionNote?: string;
  createdAt?: string;
  updatedAt?: string;
}

export interface ConsentRequestStatusResponse {
  id: string;
  status: string;
  envelopeId?: string;
}

export const consentRequestService = {
  async requestConsent(
    applicationId: string,
    body: { consentType: ConsentType; assessmentType?: string },
  ): Promise<ConsentRequest> {
    const response = await apiFetch(`/api/applications/${applicationId}/consent-requests`, {
      method: 'POST',
      body: JSON.stringify(body),
    });
    // The real reason now matters: this can refuse because the application isn't at a stage
    // where this consent type makes sense yet, not just on a generic failure.
    if (!response.ok) throw new Error(await refusalMessage(response));
    return response.json();
  },

  async getConsentsForApplication(applicationId: string): Promise<ConsentRequest[]> {
    const response = await apiFetch(`/api/applications/${applicationId}/consent-requests`);
    if (!response.ok) throw new Error('Failed to load consent requests');
    return response.json();
  },

  async getPendingManualCompletions(): Promise<ConsentRequest[]> {
    const response = await apiFetch('/api/consent-requests/pending-manual');
    if (!response.ok) throw new Error('Failed to load pending manual completions');
    return response.json();
  },

  async flagForManualHandling(id: string, reason: string): Promise<ConsentRequest> {
    const response = await apiFetch(`/api/consent-requests/${id}/manual-flag`, {
      method: 'PATCH',
      body: JSON.stringify({ reason }),
    });
    if (!response.ok) throw new Error('Failed to flag consent request for manual handling');
    return response.json();
  },

  async sendForSignature(id: string, signerEmail: string, signerName: string): Promise<ConsentRequest> {
    const response = await apiFetch(`/api/consent-requests/${id}/send`, {
      method: 'POST',
      body: JSON.stringify({ signerEmail, signerName }),
    });
    if (!response.ok) throw new Error('Failed to send consent request for signature');
    return response.json();
  },

  async recordManualCompletion(id: string, note?: string): Promise<ConsentRequest> {
    const response = await apiFetch(`/api/consent-requests/${id}/manual-completion`, {
      method: 'PATCH',
      body: JSON.stringify({ note }),
    });
    if (!response.ok) throw new Error('Failed to record manual completion');
    return response.json();
  },

  async getStatus(id: string): Promise<ConsentRequestStatusResponse> {
    const response = await apiFetch(`/api/consent-requests/${id}/status`);
    if (!response.ok) throw new Error('Failed to get consent request status');
    return response.json();
  },

  async downloadSignedDocument(id: string): Promise<void> {
    const response = await apiFetch(`/api/consent-requests/${id}/signed-document`);
    if (!response.ok) throw new Error('Failed to download signed consent document');
    const blob = await response.blob();
    const url = window.URL.createObjectURL(blob);
    const a = document.createElement('a');
    a.href = url;
    a.download = `signed-consent-${id}.pdf`;
    document.body.appendChild(a);
    a.click();
    window.URL.revokeObjectURL(url);
    a.remove();
  },
};
