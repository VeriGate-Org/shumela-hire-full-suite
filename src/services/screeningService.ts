import { apiFetch } from '@/lib/api-fetch';

/**
 * Every candidate's screening answers for a job posting, downloaded as a CSV — register #44.
 * Blob-download pattern copied from {@code eSignatureService.downloadSignedEmployeeDocument}:
 * this project's API responses are bearer-token authenticated, so a plain anchor `href` to the
 * endpoint would not carry the credential — the file has to be fetched and handed to the browser
 * as a local blob URL.
 */
export const screeningService = {
  async downloadAnswersCsv(jobPostingId: string): Promise<void> {
    const response = await apiFetch(`/api/screening/questions/job-posting/${jobPostingId}/export`);
    if (!response.ok) throw new Error('Failed to export screening answers');

    const disposition = response.headers.get('Content-Disposition') ?? '';
    const match = disposition.match(/filename=([^;]+)/);
    const filename = match ? match[1].trim() : `screening-answers-${jobPostingId}.csv`;

    const blob = await response.blob();
    const url = window.URL.createObjectURL(blob);
    const a = document.createElement('a');
    a.href = url;
    a.download = filename;
    document.body.appendChild(a);
    a.click();
    window.URL.revokeObjectURL(url);
    a.remove();
  },
};
