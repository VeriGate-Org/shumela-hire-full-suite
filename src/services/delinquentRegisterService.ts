import { apiFetch } from '@/lib/api-fetch';

export interface DelinquentRegisterIdDocument {
  id: string;
  filename: string;
  url: string;
}

export interface DelinquentRegisterCheckResult {
  matched: boolean;
  idNumber: string;
  matchedName?: string;
  matchedCategory?: string;
  matchedReason?: string;
  idDocument?: DelinquentRegisterIdDocument;
}

export const delinquentRegisterService = {
  /** Replaces the whole register with what the uploaded file contains — not a merge. */
  async upload(file: File): Promise<{ entryCount: number }> {
    const formData = new FormData();
    formData.append('file', file);

    const response = await apiFetch('/api/delinquent-register/upload', { method: 'POST', body: formData });
    if (!response.ok) throw new Error('Failed to upload delinquent register');
    return response.json();
  },

  async check(idNumber: string, applicationId?: string): Promise<DelinquentRegisterCheckResult> {
    const response = await apiFetch('/api/delinquent-register/check', {
      method: 'POST',
      body: JSON.stringify({ idNumber, applicationId }),
    });
    if (!response.ok) throw new Error('Failed to check the delinquent register');
    return response.json();
  },

  /** The candidate's own ID number already on file, to pre-fill the check — avoids retyping it. */
  async getApplicantIdNumber(applicationId: string): Promise<string> {
    const response = await apiFetch(`/api/delinquent-register/applications/${applicationId}/id-number`);
    if (!response.ok) return '';
    const body = await response.json();
    return body.idNumber || '';
  },
};
