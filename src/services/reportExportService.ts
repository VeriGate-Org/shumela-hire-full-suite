import { apiFetch } from '@/lib/api-fetch';

export interface ReportExportJob {
  id: string;
  reportType: string;
  format: string;
  status: string;
  fileUrl: string | null;
  fileSize: number | null;
  parameters: string | null;
  requestedById: string;
  requestedByName: string;
  errorMessage: string | null;
  createdAt: string;
  completedAt: string | null;
}

export interface ReportExportRequest {
  reportType: string;
  format: string;
  requestedBy: string;
  parameters?: string;
}

export const reportExportService = {
  async exportReport(data: ReportExportRequest): Promise<ReportExportJob> {
    const response = await apiFetch('/api/reports/export', {
      method: 'POST',
      body: JSON.stringify(data),
    });
    if (!response.ok) {
      const err = await response.json();
      throw new Error(err.error || 'Failed to export report');
    }
    return await response.json();
  },

  async getJobs(employeeId?: string): Promise<ReportExportJob[]> {
    const params = employeeId ? `?employeeId=${employeeId}` : '';
    const response = await apiFetch(`/api/reports/export/jobs${params}`);
    if (!response.ok) return [];
    return await response.json();
  },

  async getJob(id: string): Promise<ReportExportJob> {
    const response = await apiFetch(`/api/reports/export/jobs/${id}`);
    if (!response.ok) throw new Error('Export job not found');
    return await response.json();
  },

  async downloadJob(id: string, filenameHint: string): Promise<void> {
    const response = await apiFetch(`/api/reports/export/jobs/${id}/download`);
    if (!response.ok) throw new Error('Failed to download report');
    const blob = await response.blob();
    const url = window.URL.createObjectURL(blob);
    const a = document.createElement('a');
    a.href = url;
    a.download = filenameHint;
    document.body.appendChild(a);
    a.click();
    window.URL.revokeObjectURL(url);
    a.remove();
  },
};
