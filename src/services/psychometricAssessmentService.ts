import { apiFetch, refusalMessage } from '@/lib/api-fetch';

export type PsychometricAssessmentStatus =
  | 'PENDING_CONSENT'
  | 'SCHEDULED'
  | 'IN_PROGRESS'
  | 'COMPLETED'
  | 'CANCELLED';

export interface PsychometricAssessment {
  id: string;
  consentRequestId?: string | null;
  status: PsychometricAssessmentStatus;
  scheduledAt?: string | null;
  completedAt?: string | null;
  reportDocumentKey?: string | null;
  reportDocumentFilename?: string | null;
  recommendation?: string | null;
  requestedBy?: string;
  completedBy?: string | null;
  createdAt?: string;
  updatedAt?: string;
}

export const psychometricAssessmentService = {
  async request(applicationId: string, consentRequestId?: string): Promise<PsychometricAssessment> {
    const response = await apiFetch('/api/psychometric-assessments', {
      method: 'POST',
      body: JSON.stringify({ applicationId, consentRequestId }),
    });
    if (!response.ok) throw new Error(await refusalMessage(response));
    return response.json();
  },

  async schedule(id: string, scheduledAt: string): Promise<PsychometricAssessment> {
    const response = await apiFetch(`/api/psychometric-assessments/${id}/schedule`, {
      method: 'PATCH',
      body: JSON.stringify({ scheduledAt }),
    });
    if (!response.ok) throw new Error(await refusalMessage(response));
    return response.json();
  },

  async start(id: string): Promise<PsychometricAssessment> {
    const response = await apiFetch(`/api/psychometric-assessments/${id}/start`, { method: 'PATCH' });
    if (!response.ok) throw new Error(await refusalMessage(response));
    return response.json();
  },

  async complete(id: string, file: File, recommendation: string): Promise<PsychometricAssessment> {
    const formData = new FormData();
    formData.append('file', file);
    formData.append('recommendation', recommendation);
    const response = await apiFetch(`/api/psychometric-assessments/${id}/complete`, {
      method: 'POST',
      body: formData,
    });
    if (!response.ok) throw new Error(await refusalMessage(response));
    return response.json();
  },

  async cancel(id: string, reason?: string): Promise<PsychometricAssessment> {
    const response = await apiFetch(`/api/psychometric-assessments/${id}/cancel`, {
      method: 'PATCH',
      body: JSON.stringify({ reason }),
    });
    if (!response.ok) throw new Error(await refusalMessage(response));
    return response.json();
  },

  async getForApplication(applicationId: string): Promise<PsychometricAssessment[]> {
    const response = await apiFetch(`/api/psychometric-assessments/applications/${applicationId}`);
    if (!response.ok) throw new Error(await refusalMessage(response));
    return response.json();
  },
};
