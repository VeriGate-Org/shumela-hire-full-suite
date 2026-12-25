import { apiFetch } from '@/lib/api-fetch';

/** Register #104: a single-interview download of the same branded PDF the bulk Interviews report
 *  (register #103) produces — right from the Application page where its scores are already shown,
 *  rather than only the whole-date-range report on the Reports page. */
export const interviewReportService = {
  async downloadInterviewReportPdf(interviewId: string): Promise<void> {
    const response = await apiFetch(`/api/interviews/${interviewId}/report/pdf`);
    if (!response.ok) throw new Error('Failed to download interview report PDF');
    const blob = await response.blob();
    downloadBlob(blob, `interview-${interviewId}.pdf`);
  },
};

function downloadBlob(blob: Blob, filename: string) {
  const url = window.URL.createObjectURL(blob);
  const a = document.createElement('a');
  a.href = url;
  a.download = filename;
  document.body.appendChild(a);
  a.click();
  window.URL.revokeObjectURL(url);
  a.remove();
}
