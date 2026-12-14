'use client';

import React, { Suspense, useState, useEffect, useCallback } from 'react';
import { useSearchParams } from 'next/navigation';
import { JobProfile } from '@/types/jobProfile';
import { jobProfileService } from '@/services/jobProfileService';
import JobProfileList from '@/components/job-profiles/JobProfileList';
import JobProfileEditor from '@/components/job-profiles/JobProfileEditor';
import PageWrapper from '@/components/PageWrapper';
import IdentityBand from '@/components/record/IdentityBand';
import ErrorState from '@/components/ErrorState';
import { PlusIcon } from '@heroicons/react/24/outline';

/**
 * No DecisionBar/DistributionStrip here, unlike Job Templates — those surface a derived finding
 * (overdue-for-revision, busiest template) computed from a usage count and a revision cycle that
 * JobProfile/JobProfileVersion simply don't carry. Fabricating one here would be inventing
 * business logic the backend doesn't support.
 */
function JobProfilesPageInner() {
  const params = useSearchParams();
  const viewId = params.get('view');

  const [profiles, setProfiles] = useState<JobProfile[]>([]);
  const [selectedProfile, setSelectedProfile] = useState<JobProfile | null>(null);
  const [mode, setMode] = useState<'create' | 'edit'>('create');
  const [listError, setListError] = useState<string | null>(null);

  const loadAll = useCallback(async () => {
    try {
      setListError(null);
      const [active, archived] = await Promise.all([
        jobProfileService.getAllProfiles({ status: 'ACTIVE' }),
        jobProfileService.getAllProfiles({ status: 'ARCHIVED' }),
      ]);
      setProfiles([...active, ...archived]);
    } catch {
      setListError('Failed to load the job profile library');
    }
  }, []);

  useEffect(() => {
    loadAll();
  }, [loadAll]);

  const activeCount = profiles.filter((p) => p.status === 'ACTIVE').length;
  const archivedCount = profiles.filter((p) => p.status === 'ARCHIVED').length;
  const total = activeCount + archivedCount;

  const handleCreateNew = () => {
    setSelectedProfile(null);
    setMode('create');
  };

  const handleEdit = (profile: JobProfile) => {
    setSelectedProfile(profile);
    setMode('edit');
  };

  const handleSaved = async () => {
    await loadAll();
    setSelectedProfile(null);
    setMode('create');
  };

  // Deep-link from a requisition's "View source job profile" link. If the id doesn't match any
  // loaded profile (e.g. it was later archived and the default list is ACTIVE-only), this simply
  // doesn't pre-open anything rather than erroring.
  useEffect(() => {
    if (!viewId || profiles.length === 0) return;
    const match = profiles.find((p) => p.id === viewId);
    if (match) handleEdit(match);
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [viewId, profiles]);

  return (
    <PageWrapper>
      {listError && (
        <ErrorState
          title="Failed to load the job profile library"
          message={listError}
          onRetry={loadAll}
        />
      )}

      <IdentityBand
        eyebrow="Job profile library"
        title="Job Profiles"
        subtitle={`${total} ${total === 1 ? 'profile' : 'profiles'} · reusable role content for new requisitions — distinct from Job Templates, which generate external ad copy`}
        figures={[
          { label: 'Active', value: activeCount },
          { label: 'Archived', value: archivedCount },
        ]}
        actions={
          <button
            onClick={handleCreateNew}
            className="inline-flex items-center gap-2 px-5 py-2.5 bg-cta border-2 border-cta text-cta-foreground rounded-button font-semibold text-sm uppercase tracking-[0.05em] transition-colors hover:bg-cta-hover hover:border-cta-hover"
          >
            <PlusIcon className="w-4 h-4" />
            New Profile
          </button>
        }
      />

      <div className="grid grid-cols-1 lg:grid-cols-[340px_1fr] gap-4">
        <div className="enterprise-card overflow-hidden flex flex-col max-h-[680px]">
          <JobProfileList
            profiles={profiles}
            onEdit={handleEdit}
            onCreateNew={handleCreateNew}
            onChanged={loadAll}
            className="flex-1 min-h-0 overflow-y-auto p-4 md:p-5"
          />
        </div>

        <div className="enterprise-card overflow-hidden flex flex-col min-h-[500px]">
          <JobProfileEditor
            key={mode === 'edit' ? selectedProfile?.id : 'create'}
            jobProfile={mode === 'edit' ? selectedProfile ?? undefined : undefined}
            onSave={handleSaved}
            onCancel={handleCreateNew}
            className="h-full"
          />
        </div>
      </div>
    </PageWrapper>
  );
}

export default function JobProfilesPage() {
  // useSearchParams needs a Suspense boundary for a statically exported route.
  return (
    <Suspense fallback={null}>
      <JobProfilesPageInner />
    </Suspense>
  );
}
