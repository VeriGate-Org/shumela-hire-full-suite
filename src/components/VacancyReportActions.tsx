'use client';

import React, { useState } from 'react';
import { useToast } from '@/components/Toast';
import { useAuth } from '@/contexts/AuthContext';
import { vacancyReportService } from '@/services/vacancyReportService';

interface VacancyReportActionsProps {
  jobId: string;
}

// Must match VacancyReportController's @PreAuthorize roles exactly, per endpoint — a visible
// button whose click 403s is worse than no button at all.
const CAN_VIEW_SUMMARY_OR_RESPONSE_HANDLING = new Set(['ADMIN', 'HR_MANAGER', 'RECRUITER']);
const CAN_VIEW_SHORTLIST_PACK = new Set(['ADMIN', 'HR_MANAGER', 'RECRUITER', 'HIRING_MANAGER']);
const CAN_VIEW_DEMOGRAPHICS = new Set(['ADMIN', 'HR_MANAGER']);

export default function VacancyReportActions({ jobId }: VacancyReportActionsProps) {
  const { toast } = useToast();
  const { user } = useAuth();
  const [downloading, setDownloading] = useState<string | null>(null);

  const role = user?.role ?? '';
  const canViewSummaryOrResponseHandling = CAN_VIEW_SUMMARY_OR_RESPONSE_HANDLING.has(role);
  const canViewShortlistPack = CAN_VIEW_SHORTLIST_PACK.has(role);
  const canViewDemographics = CAN_VIEW_DEMOGRAPHICS.has(role);

  const handleDownload = async (type: 'summary' | 'shortlist' | 'response-handling' | 'demographics') => {
    setDownloading(type);
    try {
      switch (type) {
        case 'summary':
          await vacancyReportService.downloadVacancySummaryPdf(jobId);
          break;
        case 'shortlist':
          await vacancyReportService.downloadShortlistPackPdf(jobId);
          break;
        case 'response-handling':
          await vacancyReportService.downloadResponseHandlingPdf(jobId);
          break;
        case 'demographics':
          await vacancyReportService.downloadDemographicsReportPdf(jobId);
          break;
      }
    } catch (error) {
      console.error(`Failed to download ${type} report:`, error);
      toast(`Failed to download ${type} report. Please try again.`, 'error');
    } finally {
      setDownloading(null);
    }
  };

  return (
    <div className="space-y-3">
      <h4 className="text-sm font-semibold text-gray-700 uppercase tracking-wider">
        IDC Reports
      </h4>

      <div className="flex flex-wrap gap-2">
        {canViewSummaryOrResponseHandling && (
          <button
            onClick={() => handleDownload('summary')}
            disabled={downloading !== null}
            className="inline-flex items-center px-3 py-2 text-sm font-medium text-violet-700 bg-gold-50 border border-violet-200 rounded-control hover:bg-gold-100 disabled:opacity-50 disabled:cursor-not-allowed"
          >
            {downloading === 'summary' ? 'Generating...' : 'Vacancy Summary'}
          </button>
        )}

        {canViewShortlistPack && (
          <button
            onClick={() => handleDownload('shortlist')}
            disabled={downloading !== null}
            className="inline-flex items-center px-3 py-2 text-sm font-medium text-violet-700 bg-gold-50 border border-violet-200 rounded-control hover:bg-gold-100 disabled:opacity-50 disabled:cursor-not-allowed"
          >
            {downloading === 'shortlist' ? 'Generating...' : 'Shortlist Pack'}
          </button>
        )}

        {canViewSummaryOrResponseHandling && (
          <button
            onClick={() => handleDownload('response-handling')}
            disabled={downloading !== null}
            className="inline-flex items-center px-3 py-2 text-sm font-medium text-violet-700 bg-gold-50 border border-violet-200 rounded-control hover:bg-gold-100 disabled:opacity-50 disabled:cursor-not-allowed"
          >
            {downloading === 'response-handling' ? 'Generating...' : 'Response Handling'}
          </button>
        )}

        {canViewDemographics && (
          <button
            onClick={() => handleDownload('demographics')}
            disabled={downloading !== null}
            className="inline-flex items-center px-3 py-2 text-sm font-medium text-violet-700 bg-gold-50 border border-violet-200 rounded-control hover:bg-gold-100 disabled:opacity-50 disabled:cursor-not-allowed"
          >
            {downloading === 'demographics' ? 'Generating...' : 'Demographics / EE'}
          </button>
        )}
      </div>

      <p className="text-xs text-gray-500">
        Reports are generated in accordance with POPIA. Demographic data is only included where explicit consent has been provided.
      </p>
    </div>
  );
}
