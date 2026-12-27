import { apiFetch } from '@/lib/api-fetch';

/** Register #124 (planned): a branded PDF download of the candidate comparison screen (register
 *  #115) — the same comparison table, as a document the recruiter can save or share. */
export const candidateComparisonReportService = {
  async downloadComparisonPdf(requisitionId: string): Promise<void> {
    const response = await apiFetch(`/api/requisitions/${requisitionId}/candidate-comparison/report/pdf`);
    if (!response.ok) throw new Error('Failed to download candidate comparison PDF');
    const blob = await response.blob();
    downloadBlob(blob, `candidate-comparison-${requisitionId}.pdf`);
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
