'use client';

import React, { useState, useEffect, useCallback } from 'react';
import { JobProfileVersion } from '@/types/jobProfile';
import { jobProfileService } from '@/services/jobProfileService';
import ErrorState from '@/components/ErrorState';
import { CardSkeleton } from '@/components/LoadingComponents';
import JobProfileVersionCompare from './JobProfileVersionCompare';

interface JobProfileVersionHistoryProps {
  jobProfileId: string;
  className?: string;
}

/**
 * Mirrors AuditLogViewer's presentation conventions (timestamp formatting, a distinct
 * 403-vs-generic error message) without reusing its code — the endpoint/shape genuinely differs
 * (a version list, not a generic audit-entity log). No pagination: a single profile's version
 * count is expected to be small, unlike the tenant-wide audit log AuditLogViewer paginates.
 */
const JobProfileVersionHistory: React.FC<JobProfileVersionHistoryProps> = ({
  jobProfileId,
  className = '',
}) => {
  const [versions, setVersions] = useState<JobProfileVersion[]>([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const [showCompare, setShowCompare] = useState(false);

  const fetchVersions = useCallback(async () => {
    try {
      setLoading(true);
      setError(null);
      setVersions(await jobProfileService.getVersionHistory(jobProfileId));
    } catch (err) {
      setError(err instanceof Error ? err.message : 'An error occurred');
    } finally {
      setLoading(false);
    }
  }, [jobProfileId]);

  useEffect(() => {
    fetchVersions();
  }, [fetchVersions]);

  const formatTimestamp = (timestamp: string) =>
    new Date(timestamp).toLocaleString('en-US', {
      year: 'numeric',
      month: 'short',
      day: 'numeric',
      hour: '2-digit',
      minute: '2-digit',
    });

  if (loading) {
    return (
      <div className={className}>
        <CardSkeleton count={2} />
      </div>
    );
  }

  if (error) {
    return (
      <div className={className}>
        <ErrorState title="Failed to load version history" message={error} onRetry={fetchVersions} />
      </div>
    );
  }

  if (versions.length === 0) {
    return (
      <div className={`text-center p-6 text-muted-foreground text-sm ${className}`}>
        No version history yet.
      </div>
    );
  }

  return (
    <div className={className}>
      <div className="flex items-center justify-between mb-3">
        <span className="text-xs font-semibold uppercase tracking-wide text-muted-foreground">
          {showCompare ? 'Compare versions' : 'Version history'}
        </span>
        {versions.length >= 2 && (
          <button
            onClick={() => setShowCompare((v) => !v)}
            className="text-xs font-medium text-cta hover:underline"
          >
            {showCompare ? 'Back to list' : 'Compare versions'}
          </button>
        )}
      </div>

      {showCompare ? (
        <JobProfileVersionCompare versions={versions} />
      ) : (
      <div className="space-y-3">
        {versions.map((version) => (
          <div key={version.id} className="border border-border rounded-card p-3">
            <div className="flex items-center justify-between">
              <span className="text-sm font-semibold text-foreground">Version {version.versionNumber}</span>
              <span className="text-xs text-muted-foreground">{formatTimestamp(version.createdAt)}</span>
            </div>
            <p className="text-xs text-muted-foreground mt-1">
              {version.changedByName || 'Unknown user'}
            </p>
            <p className="text-xs text-foreground mt-1.5">
              {version.changeReason && version.changeReason.trim() ? version.changeReason : 'No reason given'}
            </p>
          </div>
        ))}
      </div>
      )}
    </div>
  );
};

export default JobProfileVersionHistory;
