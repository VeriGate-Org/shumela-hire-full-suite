'use client';

import React, { useCallback, useEffect, useMemo, useState } from 'react';
import { usePathname, useRouter } from 'next/navigation';
import { ArrowLeftIcon, CheckBadgeIcon, DocumentArrowDownIcon } from '@heroicons/react/24/outline';
import PageWrapper from '@/components/PageWrapper';
import IdentityBand from '@/components/record/IdentityBand';
import ErrorState from '@/components/ErrorState';
import { FormSkeleton } from '@/components/LoadingComponents';
import Modal from '@/components/Modal';
import PreferredCandidateBanner from '@/components/requisitions/PreferredCandidateBanner';
import SignOffPanel from '@/components/requisitions/SignOffPanel';
import { useToast } from '@/components/Toast';
import { apiFetch, refusalMessage } from '@/lib/api-fetch';
import { candidateComparisonReportService } from '@/services/candidateComparisonReportService';
import {
  CandidateComparisonResponse,
  CandidateComparisonRow,
  CategoryScore,
  RECOMMENDATION_BAND_LABELS,
  BAND_LABELS,
} from '@/types/candidateComparison';

/** One metric row's label and how to pull a category's score (and its weight) out of the response. */
const CATEGORY_ROWS: Array<{
  key: 'qualifications' | 'experience' | 'assessments' | 'interview';
  weightKey: 'qualificationsWeight' | 'experienceWeight' | 'assessmentsWeight' | 'interviewWeight';
  label: string;
}> = [
  { key: 'qualifications', weightKey: 'qualificationsWeight', label: 'Qualifications' },
  { key: 'experience', weightKey: 'experienceWeight', label: 'Experience' },
  { key: 'assessments', weightKey: 'assessmentsWeight', label: 'Assessments' },
  { key: 'interview', weightKey: 'interviewWeight', label: 'Interview' },
];

function formatCategory(category: CategoryScore): string {
  if (!category.available) return '—';
  return category.rawScale === '0-100' ? `${Math.round(category.rawValue!)}` : `${category.rawValue!.toFixed(1)} / 5`;
}

function formatDemographic(value: string | null): string {
  return value && value.trim() ? value : 'Not captured';
}

export default function CandidateComparisonClientPage() {
  // Static export: the page is pre-rendered once with the placeholder id "_" (see
  // ShumelaHireFrontendStack.cs' /requisitions/* CloudFront Function, which special-cases
  // /requisitions/<id>/compare the same way it already special-cases /requisitions/new). The
  // real requisition id comes from the browser URL, not useParams().
  const pathname = usePathname();
  const router = useRouter();
  const requisitionId = useMemo(() => {
    const parts = pathname.split('/').filter(Boolean);
    return parts.length >= 3 ? parts[1] : '';
  }, [pathname]);

  const { toast } = useToast();

  const [comparison, setComparison] = useState<CandidateComparisonResponse | null>(null);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);

  const [preferredModalCandidate, setPreferredModalCandidate] = useState<CandidateComparisonRow | null>(null);
  const [justification, setJustification] = useState('');
  const [submitting, setSubmitting] = useState(false);
  const [clearing, setClearing] = useState(false);
  const [downloadingPdf, setDownloadingPdf] = useState(false);

  const fetchComparison = useCallback(async () => {
    try {
      setLoading(true);
      setError(null);
      const response = await apiFetch(`/api/requisitions/${requisitionId}/candidate-comparison`);
      if (!response.ok) {
        throw new Error(response.status === 404 ? 'Requisition not found' : await refusalMessage(response));
      }
      setComparison(await response.json());
    } catch (err) {
      setError(err instanceof Error ? err.message : 'An error occurred');
    } finally {
      setLoading(false);
    }
  }, [requisitionId]);

  useEffect(() => {
    if (requisitionId) fetchComparison();
  }, [requisitionId, fetchComparison]);

  const openPreferredModal = (candidate: CandidateComparisonRow) => {
    setJustification(comparison?.preferredApplicationId === candidate.applicationId
      ? comparison.preferredCandidateJustification ?? ''
      : '');
    setPreferredModalCandidate(candidate);
  };

  const submitPreferred = async () => {
    if (!preferredModalCandidate || !justification.trim()) return;
    try {
      setSubmitting(true);
      const response = await apiFetch(`/api/requisitions/${requisitionId}/candidate-comparison/preferred-candidate`, {
        method: 'POST',
        body: JSON.stringify({ applicationId: preferredModalCandidate.applicationId, justification: justification.trim() }),
      });
      if (!response.ok) throw new Error(await refusalMessage(response));
      toast(`${preferredModalCandidate.candidateName ?? 'Candidate'} marked as preferred`, 'success');
      setPreferredModalCandidate(null);
      await fetchComparison();
    } catch (err) {
      toast(err instanceof Error ? err.message : 'Could not record the decision', 'error');
    } finally {
      setSubmitting(false);
    }
  };

  const clearPreferred = async () => {
    try {
      setClearing(true);
      const response = await apiFetch(`/api/requisitions/${requisitionId}/candidate-comparison/preferred-candidate`, {
        method: 'DELETE',
      });
      if (!response.ok) throw new Error(await refusalMessage(response));
      toast('Preferred-candidate decision cleared', 'success');
      await fetchComparison();
    } catch (err) {
      toast(err instanceof Error ? err.message : 'Could not clear the decision', 'error');
    } finally {
      setClearing(false);
    }
  };

  const downloadPdf = async () => {
    try {
      setDownloadingPdf(true);
      await candidateComparisonReportService.downloadComparisonPdf(requisitionId);
    } catch (err) {
      toast(err instanceof Error ? err.message : 'Could not download the comparison PDF', 'error');
    } finally {
      setDownloadingPdf(false);
    }
  };

  const backButton = (
    <button
      type="button"
      onClick={() => router.push(`/requisitions/${requisitionId}`)}
      className="inline-flex items-center gap-1.5 text-sm text-muted-foreground hover:text-foreground mb-4"
    >
      <ArrowLeftIcon className="w-4 h-4" />
      Back to requisition
    </button>
  );

  const downloadButton = (
    <button
      type="button"
      onClick={downloadPdf}
      disabled={downloadingPdf}
      className="inline-flex items-center gap-1.5 text-sm font-semibold text-primary hover:text-primary/80 disabled:opacity-50 disabled:cursor-not-allowed mb-4"
    >
      <DocumentArrowDownIcon className="w-4 h-4" />
      {downloadingPdf ? 'Generating…' : 'Download PDF'}
    </button>
  );

  if (loading) {
    return (
      <PageWrapper>
        {backButton}
        <IdentityBand eyebrow="Candidate comparison" title="Requisition" subtitle="Loading…" />
        <div className="mt-6"><FormSkeleton /></div>
      </PageWrapper>
    );
  }

  if (error || !comparison) {
    return (
      <PageWrapper>
        {backButton}
        <IdentityBand eyebrow="Candidate comparison" title="Requisition" subtitle={error ?? 'Not found'} />
        <div className="mt-6">
          <ErrorState message={error ?? 'Could not load this comparison'} onRetry={fetchComparison} />
        </div>
      </PageWrapper>
    );
  }

  const preferredCandidate = comparison.candidates.find((c) => c.applicationId === comparison.preferredApplicationId);

  return (
    <PageWrapper>
      <div className="flex items-center justify-between">
        {backButton}
        {downloadButton}
      </div>

      <IdentityBand
        eyebrow="Candidate comparison"
        title={comparison.jobTitle ?? 'Requisition'}
        subtitle={`${BAND_LABELS[comparison.band]} band weighting`}
        figures={[
          { label: 'Candidates', value: String(comparison.candidates.length) },
          { label: 'Weighting', value: BAND_LABELS[comparison.band] },
        ]}
      />

      <div className="mt-6">
      {comparison.bandWeightingDefaulted && (
        <div className="enterprise-card bg-warning-bg border border-warning text-warning-on-tint text-sm px-4 py-3 mb-4">
          This requisition has no occupational level on file, so category weighting defaulted to the Standard band.
          Set the occupational level on the requisition to use the correct weighting for this role.
        </div>
      )}

      {preferredCandidate && (
        <PreferredCandidateBanner
          candidateName={preferredCandidate.candidateName ?? 'Candidate'}
          justification={comparison.preferredCandidateJustification}
          markedBy={comparison.preferredCandidateMarkedBy}
          markedAt={comparison.preferredCandidateMarkedAt}
          onClear={clearPreferred}
          clearing={clearing}
        />
      )}

      {comparison.preferredApplicationId && (
        <SignOffPanel requisitionId={requisitionId} hasPreferredCandidate={!!comparison.preferredApplicationId} />
      )}

      {comparison.candidates.length === 0 ? (
        <div className="enterprise-card py-16 px-4 text-center text-muted-foreground">
          No candidates have been interviewed for this requisition yet.
        </div>
      ) : (
        <div className="enterprise-card overflow-x-auto">
          <table className="w-full border-collapse text-sm">
            <thead>
              <tr className="border-b border-border">
                <th className="text-left align-top font-medium text-muted-foreground py-3 pr-4 sticky left-0 bg-card min-w-[160px]">
                  Candidate
                </th>
                {comparison.candidates.map((candidate) => (
                  <th key={candidate.applicationId} className="text-left py-3 px-4 min-w-[220px] align-top">
                    <div className="font-semibold text-foreground">{candidate.candidateName ?? 'Candidate'}</div>
                    {candidate.preferred ? (
                      <span className="inline-flex items-center gap-1 mt-1 text-xs font-medium text-success-on-tint">
                        <CheckBadgeIcon className="w-4 h-4" />
                        Preferred
                      </span>
                    ) : (
                      <button
                        type="button"
                        onClick={() => openPreferredModal(candidate)}
                        className="text-xs font-medium text-primary hover:underline mt-1"
                      >
                        Mark as preferred
                      </button>
                    )}
                  </th>
                ))}
              </tr>
            </thead>
            <tbody>
              <tr className="border-b border-border bg-muted/30">
                <td className="py-2.5 pr-4 align-top font-medium text-foreground sticky left-0 bg-muted/30">Gender</td>
                {comparison.candidates.map((c) => (
                  <td key={c.applicationId} className="py-2.5 px-4 align-top text-foreground">{formatDemographic(c.gender)}</td>
                ))}
              </tr>
              <tr className="border-b border-border">
                <td className="py-2.5 pr-4 align-top font-medium text-foreground sticky left-0 bg-card">Race</td>
                {comparison.candidates.map((c) => (
                  <td key={c.applicationId} className="py-2.5 px-4 align-top text-foreground">{formatDemographic(c.race)}</td>
                ))}
              </tr>
              <tr className="border-b border-border bg-muted/30">
                <td className="py-2.5 pr-4 align-top font-medium text-foreground sticky left-0 bg-muted/30">Disability status</td>
                {comparison.candidates.map((c) => (
                  <td key={c.applicationId} className="py-2.5 px-4 align-top text-foreground">{formatDemographic(c.disabilityStatus)}</td>
                ))}
              </tr>

              {CATEGORY_ROWS.map(({ key, weightKey, label }, idx) => {
                const striped = (3 + idx) % 2 === 0;
                return (
                  <tr key={key} className={`border-b border-border ${striped ? 'bg-muted/30' : ''}`}>
                    <td className={`py-2.5 pr-4 align-top sticky left-0 ${striped ? 'bg-muted/30' : 'bg-card'}`}>
                      <div className="font-medium text-foreground">{label}</div>
                      <div className="text-xs text-muted-foreground mt-0.5">
                        {Math.round(comparison[weightKey] * 100)}% weight
                      </div>
                    </td>
                    {comparison.candidates.map((c) => (
                      <td key={c.applicationId} className="py-2.5 px-4 align-top text-foreground" title={c[key].unavailableReason ?? undefined}>
                        {formatCategory(c[key])}
                      </td>
                    ))}
                  </tr>
                );
              })}

              <tr className="border-t-2 border-b border-border bg-muted/30">
                <td className="py-3 pr-4 align-top font-semibold text-foreground sticky left-0 bg-muted/30">Overall Score</td>
                {comparison.candidates.map((c) => (
                  <td key={c.applicationId} className="py-3 px-4 align-top font-semibold text-foreground">
                    {c.overallScorePercent !== null ? `${Math.round(c.overallScorePercent)}%` : 'Not yet scorable'}
                    {c.scoredWeightFraction < 1 && c.overallScorePercent !== null && (
                      <div className="text-xs font-normal text-muted-foreground mt-0.5">
                        based on {Math.round(c.scoredWeightFraction * 100)}% of the model
                      </div>
                    )}
                  </td>
                ))}
              </tr>
              <tr>
                <td className="py-3 pr-4 align-top font-medium text-foreground sticky left-0 bg-card">Recommendation</td>
                {comparison.candidates.map((c) => (
                  <td key={c.applicationId} className="py-3 px-4 align-top text-foreground">
                    {c.recommendationBand ? RECOMMENDATION_BAND_LABELS[c.recommendationBand] : '—'}
                  </td>
                ))}
              </tr>
            </tbody>
          </table>
        </div>
      )}

      <Modal
        open={preferredModalCandidate !== null}
        onClose={() => setPreferredModalCandidate(null)}
        title="Mark as preferred candidate"
        subtitle={preferredModalCandidate?.candidateName ?? undefined}
        dirty={justification.trim().length > 0}
        footer={(
          <>
            <button
              type="button"
              onClick={() => setPreferredModalCandidate(null)}
              className="px-4 py-2 text-sm font-medium text-muted-foreground hover:text-foreground"
            >
              Cancel
            </button>
            <button
              type="button"
              onClick={submitPreferred}
              disabled={submitting || !justification.trim()}
              className="px-4 py-2 text-sm font-medium bg-primary text-primary-foreground rounded-md disabled:opacity-50"
            >
              {submitting ? 'Saving…' : 'Confirm'}
            </button>
          </>
        )}
      >
        <label htmlFor="preferred-justification" className="block text-sm font-medium text-foreground mb-2">
          Why is this the preferred candidate?
        </label>
        <textarea
          id="preferred-justification"
          value={justification}
          onChange={(e) => setJustification(e.target.value)}
          rows={4}
          className="w-full rounded-md border border-border bg-background px-3 py-2 text-sm"
          placeholder="e.g. Strongest technical interview and most relevant project-finance experience."
        />
      </Modal>
      </div>
    </PageWrapper>
  );
}
