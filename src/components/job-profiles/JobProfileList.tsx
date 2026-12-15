'use client';

import React, { useState, useMemo } from 'react';
import { JobProfile } from '@/types/jobProfile';
import { jobProfileService } from '@/services/jobProfileService';
import { useAuth } from '@/contexts/AuthContext';
import {
  PlusIcon,
  PencilIcon,
  ArchiveBoxIcon,
  ArchiveBoxXMarkIcon,
  MagnifyingGlassIcon,
} from '@heroicons/react/24/outline';
import StatusPill from '@/components/StatusPill';
import ConfirmDialog from '@/components/ConfirmDialog';

interface JobProfileListProps {
  profiles: JobProfile[];
  onEdit: (profile: JobProfile) => void;
  onCreateNew: () => void;
  onChanged: () => void;
  className?: string;
}

const JobProfileList: React.FC<JobProfileListProps> = ({
  profiles,
  onEdit,
  onCreateNew,
  onChanged,
  className = '',
}) => {
  const { user } = useAuth();
  const canArchive = user?.role === 'ADMIN' || user?.role === 'HR_MANAGER';

  const [search, setSearch] = useState('');
  const [actionError, setActionError] = useState<string | null>(null);
  const [archivingId, setArchivingId] = useState<string | null>(null);
  const [confirmDialog, setConfirmDialog] = useState<{
    open: boolean;
    title: string;
    message: string;
    onConfirm: () => void;
  }>({ open: false, title: '', message: '', onConfirm: () => {} });

  const filtered = useMemo(() => {
    if (!search.trim()) return profiles;
    const term = search.toLowerCase();
    return profiles.filter(
      (p) => p.title.toLowerCase().includes(term) || p.department.toLowerCase().includes(term)
    );
  }, [profiles, search]);

  const requestArchive = (profile: JobProfile) => {
    const archiving = profile.status === 'ACTIVE';
    setConfirmDialog({
      open: true,
      title: archiving ? 'Archive job profile' : 'Reactivate job profile',
      message: archiving
        ? `Archive "${profile.title}"? It will no longer appear when building new requisitions.`
        : `Reactivate "${profile.title}"? It will become selectable again when building new requisitions.`,
      onConfirm: async () => {
        setConfirmDialog((prev) => ({ ...prev, open: false }));
        try {
          setArchivingId(profile.id);
          setActionError(null);
          if (archiving) {
            await jobProfileService.archiveProfile(profile.id);
          } else {
            await jobProfileService.reactivateProfile(profile.id);
          }
          onChanged();
        } catch {
          setActionError(archiving ? 'Failed to archive job profile' : 'Failed to reactivate job profile');
        } finally {
          setArchivingId(null);
        }
      },
    });
  };

  return (
    <div className={className}>
      <div className="mb-5">
        <h2 className="text-lg font-bold text-foreground">Job Profiles</h2>
        <p className="text-sm text-muted-foreground mt-0.5">Reusable role content for new requisitions</p>
        <button
          onClick={onCreateNew}
          className="mt-3 w-full inline-flex items-center justify-center whitespace-nowrap px-4 py-2 border-2 border-cta text-sm font-medium rounded-full text-cta-on-surface bg-transparent hover:bg-cta hover:text-cta-foreground uppercase tracking-wider transition-colors"
        >
          <PlusIcon className="w-4 h-4 mr-2" />
          New Profile
        </button>
      </div>

      <div className="relative mb-5">
        <MagnifyingGlassIcon className="w-4 h-4 absolute left-3 top-1/2 transform -translate-y-1/2 text-muted-foreground" />
        <input
          type="text"
          placeholder="Search profiles..."
          aria-label="Search job profiles"
          value={search}
          onChange={(e) => setSearch(e.target.value)}
          className="w-full pl-10 pr-4 py-2 border border-border rounded-control bg-background text-foreground text-sm focus:ring-2 focus:ring-cta/40 focus:border-primary"
        />
      </div>

      {actionError && (
        <div className="mb-5 p-4 bg-destructive/10 border border-destructive/30 rounded-card">
          <div className="text-destructive text-sm">{actionError}</div>
          <button
            onClick={() => setActionError(null)}
            className="mt-2 text-xs text-destructive hover:text-destructive/80"
          >
            Dismiss
          </button>
        </div>
      )}

      {filtered.length === 0 ? (
        <div className="text-center py-12">
          <div className="text-muted-foreground mb-4">
            {profiles.length === 0 ? 'No job profiles yet' : 'No profiles match your search'}
          </div>
          {profiles.length === 0 && (
            <button
              onClick={onCreateNew}
              className="inline-flex items-center px-4 py-2 border-2 border-cta text-sm font-medium rounded-full text-cta-on-surface bg-transparent hover:bg-cta hover:text-cta-foreground uppercase tracking-wider transition-colors"
            >
              <PlusIcon className="w-4 h-4 mr-2" />
              Create your first profile
            </button>
          )}
        </div>
      ) : (
        <div className="grid grid-cols-1 gap-4">
          {filtered.map((profile) => (
            <div
              key={profile.id}
              className={`rounded-card border ${
                profile.status === 'ARCHIVED' ? 'opacity-60 border-border' : 'border-border hover:shadow-md'
              } transition-shadow bg-card`}
            >
              <div className="p-4">
                <div className="flex items-start justify-between gap-2">
                  <div className="min-w-0">
                    <h3 className="text-sm font-semibold text-foreground truncate">{profile.title}</h3>
                    <p className="text-xs text-muted-foreground mt-0.5 truncate">{profile.department}</p>
                  </div>
                  <StatusPill value={profile.status} domain="jobProfileStatus" size="sm" />
                </div>
                <div className="flex items-center gap-2 mt-2.5">
                  <p className="text-xs text-muted-foreground">Version {profile.currentVersionNumber}</p>
                  {profile.jobGrade && (
                    <span className="inline-block px-1.5 py-0.5 text-[10px] font-medium uppercase tracking-[0.05em] bg-muted text-muted-foreground rounded-[2px]">
                      {profile.jobGrade}
                    </span>
                  )}
                </div>
              </div>

              <div className="px-4 py-3 border-t border-border flex items-center gap-1">
                <button
                  onClick={() => onEdit(profile)}
                  className="p-1.5 text-muted-foreground hover:text-cta transition-colors rounded-control hover:bg-accent"
                  aria-label={`Edit job profile ${profile.title}`}
                  title="Edit"
                >
                  <PencilIcon className="w-4 h-4" />
                </button>

                {canArchive && (
                  <button
                    onClick={() => requestArchive(profile)}
                    disabled={archivingId === profile.id}
                    className="p-1.5 text-muted-foreground hover:text-orange-600 transition-colors rounded-control hover:bg-accent disabled:opacity-50"
                    aria-label={
                      profile.status === 'ACTIVE'
                        ? `Archive job profile ${profile.title}`
                        : `Reactivate job profile ${profile.title}`
                    }
                    title={profile.status === 'ACTIVE' ? 'Archive' : 'Reactivate'}
                  >
                    {profile.status === 'ACTIVE' ? (
                      <ArchiveBoxIcon className="w-4 h-4" />
                    ) : (
                      <ArchiveBoxXMarkIcon className="w-4 h-4" />
                    )}
                  </button>
                )}
              </div>
            </div>
          ))}
        </div>
      )}

      <ConfirmDialog
        open={confirmDialog.open}
        title={confirmDialog.title}
        message={confirmDialog.message}
        confirmLabel="Confirm"
        variant="warning"
        onConfirm={confirmDialog.onConfirm}
        onCancel={() => setConfirmDialog((prev) => ({ ...prev, open: false }))}
      />
    </div>
  );
};

export default JobProfileList;
