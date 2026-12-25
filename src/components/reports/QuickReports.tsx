'use client';

import { useEffect, useState } from 'react';
import { DocumentArrowDownIcon, ArrowPathIcon, ArchiveBoxIcon } from '@heroicons/react/24/outline';
import { apiFetch } from '@/lib/api-fetch';
import { useToast } from '@/components/Toast';

interface ReportTypeInfo {
  name: string;
  description: string;
  fields: string[];
}

/**
 * Register #72: these endpoints were always real and DB-backed — applications, interviews,
 * applicants, performance, hiring trends, executive summary CSV, and bulk ZIP — but the only
 * frontend that ever called them was ReportingDashboard.tsx, which nothing imported. Folded in
 * here rather than wired in as its own page: its Custom Builder, Advanced Builder and Scheduled
 * tabs duplicated (and in the scheduler's case, were buggier than) what the Build/Saved/Scheduled
 * tabs on this page already do for real.
 */
const PATH_BY_TYPE: Record<string, (params: string) => string> = {
  applications: (params) => `/api/reports/applications/csv?${params}`,
  interviews: (params) => `/api/reports/interviews/csv?${params}`,
  applicants: () => '/api/reports/applicants/csv',
  performance: (params) => `/api/reports/performance/csv?${params}`,
  trends: () => '/api/reports/hiring-trends/csv',
  executive: (params) => `/api/reports/executive-summary/csv?${params}`,
};

// Register #103: the Interviews report is the only one with a PDF counterpart so far — a
// readable, branded summary alongside the CSV's complete raw data. Not every report type needs
// one; this map (rather than a blanket "every type also has PDF") is how a future report opts in.
const PDF_PATH_BY_TYPE: Record<string, (params: string) => string> = {
  interviews: (params) => `/api/reports/interviews/pdf?${params}`,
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

export default function QuickReports() {
  const { toast } = useToast();
  const [reportTypes, setReportTypes] = useState<Record<string, ReportTypeInfo>>({});
  const [loading, setLoading] = useState(true);
  const [downloadingType, setDownloadingType] = useState<string | null>(null);
  const [downloadingFormat, setDownloadingFormat] = useState<'csv' | 'pdf' | null>(null);

  const [bulkTypes, setBulkTypes] = useState<string[]>([]);
  const [bulkStart, setBulkStart] = useState('');
  const [bulkEnd, setBulkEnd] = useState('');
  const [bulkExporting, setBulkExporting] = useState(false);

  useEffect(() => {
    apiFetch('/api/reports/types')
      .then((res) => (res.ok ? res.json() : {}))
      .then(setReportTypes)
      .catch(() => setReportTypes({}))
      .finally(() => setLoading(false));
  }, []);

  const params = () => {
    const p = new URLSearchParams();
    if (bulkStart) p.append('startDate', bulkStart);
    if (bulkEnd) p.append('endDate', bulkEnd);
    return p.toString();
  };

  const handleDownload = async (type: string, format: 'csv' | 'pdf' = 'csv') => {
    const buildPath = format === 'pdf' ? PDF_PATH_BY_TYPE[type] : PATH_BY_TYPE[type];
    if (!buildPath) return;
    setDownloadingType(type);
    setDownloadingFormat(format);
    try {
      const response = await apiFetch(buildPath(params()));
      if (!response.ok) throw new Error('Failed to generate report');
      const blob = await response.blob();
      downloadBlob(blob, `${type}-report-${new Date().toISOString().split('T')[0]}.${format}`);
    } catch {
      toast('Could not generate that report. Try again.', 'error');
    } finally {
      setDownloadingType(null);
      setDownloadingFormat(null);
    }
  };

  const toggleBulkType = (type: string) => {
    setBulkTypes((prev) =>
      prev.includes(type) ? prev.filter((t) => t !== type) : [...prev, type],
    );
  };

  const handleBulkExport = async () => {
    setBulkExporting(true);
    try {
      const response = await apiFetch('/api/reports/bulk/zip', {
        method: 'POST',
        body: JSON.stringify({ reportTypes: bulkTypes, startDate: bulkStart, endDate: bulkEnd }),
      });
      if (!response.ok) throw new Error('Failed to generate bulk export');
      const blob = await response.blob();
      downloadBlob(blob, `bulk-reports-${new Date().toISOString().split('T')[0]}.zip`);
    } catch {
      toast('Could not generate the bulk export. Try again.', 'error');
    } finally {
      setBulkExporting(false);
    }
  };

  if (loading) {
    return (
      <div className="flex items-center justify-center py-16">
        <ArrowPathIcon className="h-6 w-6 animate-spin text-muted-foreground" />
      </div>
    );
  }

  const types = Object.entries(reportTypes);

  return (
    <div className="space-y-6">
      <div className="bg-card border border-border rounded-card shadow-sm p-6">
        <h3 className="text-[1.0625rem] font-bold text-foreground mb-1">Quick reports</h3>
        <p className="text-[0.8125rem] text-muted-foreground mb-5">
          Pre-configured reports, one click to download.
        </p>
        {types.length === 0 ? (
          <p className="text-sm text-muted-foreground">No quick report types are available right now.</p>
        ) : (
          <div className="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-3 gap-4">
            {types.map(([key, info]) => (
              <div key={key} className="border border-border rounded-control p-4">
                <p className="text-sm font-semibold text-foreground">{info.name}</p>
                <p className="text-xs text-muted-foreground mt-1 mb-3">{info.description}</p>
                <div className="flex items-center gap-4">
                  <button
                    type="button"
                    onClick={() => handleDownload(key, 'csv')}
                    disabled={downloadingType !== null || !PATH_BY_TYPE[key]}
                    className="inline-flex items-center gap-1.5 text-xs font-semibold text-primary hover:text-primary/80 disabled:opacity-50 disabled:cursor-not-allowed"
                  >
                    <DocumentArrowDownIcon className="h-4 w-4" />
                    {downloadingType === key && downloadingFormat === 'csv' ? 'Generating...' : 'Download CSV'}
                  </button>
                  {PDF_PATH_BY_TYPE[key] && (
                    <button
                      type="button"
                      onClick={() => handleDownload(key, 'pdf')}
                      disabled={downloadingType !== null}
                      className="inline-flex items-center gap-1.5 text-xs font-semibold text-primary hover:text-primary/80 disabled:opacity-50 disabled:cursor-not-allowed"
                    >
                      <DocumentArrowDownIcon className="h-4 w-4" />
                      {downloadingType === key && downloadingFormat === 'pdf' ? 'Generating...' : 'Download PDF'}
                    </button>
                  )}
                </div>
              </div>
            ))}
          </div>
        )}
      </div>

      <div className="bg-card border border-border rounded-card shadow-sm p-6">
        <h3 className="text-[1.0625rem] font-bold text-foreground mb-1">Bulk export</h3>
        <p className="text-[0.8125rem] text-muted-foreground mb-5">
          Download several quick reports together as one ZIP file.
        </p>

        <div className="space-y-2 mb-4">
          {types.map(([key, info]) => (
            <label key={key} className="flex items-center gap-2 text-sm text-foreground">
              <input
                type="checkbox"
                checked={bulkTypes.includes(key)}
                onChange={() => toggleBulkType(key)}
              />
              {info.name}
            </label>
          ))}
        </div>

        <div className="grid grid-cols-2 gap-4 mb-4 max-w-md">
          <div>
            <label className="block text-xs font-medium text-muted-foreground mb-1">Start date</label>
            <input
              type="date"
              value={bulkStart}
              onChange={(e) => setBulkStart(e.target.value)}
              className="w-full border border-border rounded-control px-3 py-2 text-sm bg-background text-foreground"
            />
          </div>
          <div>
            <label className="block text-xs font-medium text-muted-foreground mb-1">End date</label>
            <input
              type="date"
              value={bulkEnd}
              onChange={(e) => setBulkEnd(e.target.value)}
              className="w-full border border-border rounded-control px-3 py-2 text-sm bg-background text-foreground"
            />
          </div>
        </div>

        <button
          type="button"
          onClick={handleBulkExport}
          disabled={bulkTypes.length === 0 || bulkExporting}
          className="inline-flex items-center gap-2 px-4 py-2 rounded-control text-sm font-semibold bg-primary text-primary-foreground hover:bg-primary/90 disabled:opacity-50 disabled:cursor-not-allowed"
        >
          <ArchiveBoxIcon className="h-4 w-4" />
          {bulkExporting ? 'Generating...' : `Export ${bulkTypes.length || ''} as ZIP`.trim()}
        </button>
      </div>
    </div>
  );
}
