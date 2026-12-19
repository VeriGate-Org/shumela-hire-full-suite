import { apiFetch, refusalMessage } from '@/lib/api-fetch';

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

  /**
   * No ID number is ever passed in — the backend resolves it from the candidate's own stored
   * profile and refuses outright (with a message explaining why) when nothing is on file.
   */
  async check(applicationId: string): Promise<DelinquentRegisterCheckResult> {
    const response = await apiFetch('/api/delinquent-register/check', {
      method: 'POST',
      body: JSON.stringify({ applicationId }),
    });
    if (!response.ok) throw new Error(await refusalMessage(response));
    return response.json();
  },
};
