'use client';

import React, { useCallback, useEffect, useState } from 'react';
import PageWrapper from '@/components/PageWrapper';
import IdentityBand from '@/components/record/IdentityBand';
import { useAuth } from '@/contexts/AuthContext';
import { useToast } from '@/components/Toast';
import { documentLibraryService } from '@/services/documentLibraryService';
import { DocumentLibraryItem } from '@/types/documentLibrary';
import FileUploadDropzone from '@/components/documents/FileUploadDropzone';
import { ArrowDownTrayIcon, TrashIcon, DocumentTextIcon } from '@heroicons/react/24/outline';

/**
 * Standalone management screen for the interview-guide library (register #56) — without this,
 * the library can only ever be seeded mid-schedule from InterviewScheduler, which undercuts
 * "built up once and reused."
 */
export default function InterviewGuidesPage() {
  const { user } = useAuth();
  const { toast } = useToast();
  // Matches DocumentLibraryController's upload roles. HR_ADMINISTRATOR was missing here while the
  // backend admitted it, so the one role whose job is maintaining recruitment paperwork was the
  // one role shut out of the library screen.
  const hasAccess = ['ADMIN', 'HR_MANAGER', 'RECRUITER', 'HR_ADMINISTRATOR'].includes(user?.role ?? '');

  const [items, setItems] = useState<DocumentLibraryItem[]>([]);
  const [loading, setLoading] = useState(true);
  const [title, setTitle] = useState('');
  const [description, setDescription] = useState('');
  const [uploading, setUploading] = useState(false);

  const load = useCallback(async () => {
    setLoading(true);
    try {
      setItems(await documentLibraryService.getAll('INTERVIEW_GUIDE'));
    } catch {
      setItems([]);
    } finally {
      setLoading(false);
    }
  }, []);

  useEffect(() => {
    load();
  }, [load]);

  if (!hasAccess) {
    return (
      <PageWrapper>
        <IdentityBand eyebrow="Recruitment" title="Interview Guides" subtitle="You do not have permission to view this page" />
        <div className="enterprise-card p-8 text-center">
          <p className="text-sm text-muted-foreground">Managed by administrators, HR managers, recruiters and HR administrators.</p>
        </div>
      </PageWrapper>
    );
  }

  const handleUpload = async (file: File) => {
    if (!title.trim()) {
      toast('A title is required before uploading', 'info');
      return;
    }
    setUploading(true);
    try {
      await documentLibraryService.upload(title, description || undefined, 'INTERVIEW_GUIDE', file);
      toast('Interview guide uploaded', 'success');
      setTitle('');
      setDescription('');
      await load();
    } catch {
      toast('Failed to upload interview guide', 'error');
    } finally {
      setUploading(false);
    }
  };

  const handleDownload = async (id: string) => {
    try {
      const url = await documentLibraryService.getDownloadUrl(id);
      window.open(url, '_blank');
    } catch {
      toast('Failed to get download link', 'error');
    }
  };

  const handleDeactivate = async (id: string) => {
    if (!window.confirm('Retire this interview guide? It will no longer appear in the picker.')) return;
    try {
      await documentLibraryService.deactivate(id);
      toast('Interview guide retired', 'success');
      await load();
    } catch {
      toast('Failed to retire interview guide', 'error');
    }
  };

  return (
    <PageWrapper>
      <IdentityBand
        eyebrow="Recruitment"
        title="Interview Guides"
        subtitle="Build up a reusable library once, instead of uploading a fresh copy for every interview"
      />

      <div className="space-y-6">
        <div className="enterprise-card p-5">
          <h2 className="text-sm font-bold text-foreground mb-3">Upload a new guide</h2>
          <div className="space-y-3">
            <input
              type="text"
              value={title}
              onChange={(e) => setTitle(e.target.value)}
              placeholder="Title (e.g. Technical Interview Guide — Engineering)"
              className="w-full px-3 py-2 border border-border rounded-control text-sm"
            />
            <input
              type="text"
              value={description}
              onChange={(e) => setDescription(e.target.value)}
              placeholder="Description (optional)"
              className="w-full px-3 py-2 border border-border rounded-control text-sm"
            />
            <FileUploadDropzone onFileSelect={handleUpload} selectedFile={null} onClear={() => {}} uploading={uploading} />
          </div>
        </div>

        <div className="enterprise-card overflow-hidden">
          <div className="px-5 py-4 border-b border-border">
            <h2 className="text-sm font-bold text-foreground">Library</h2>
          </div>
          {loading ? (
            <p className="p-5 text-sm text-muted-foreground">Loading…</p>
          ) : items.length === 0 ? (
            <p className="p-5 text-sm text-muted-foreground">No interview guides uploaded yet.</p>
          ) : (
            <div className="divide-y divide-border">
              {items.map((item) => (
                <div key={item.id} className="flex items-center justify-between px-5 py-3">
                  <div className="flex items-center gap-3">
                    <DocumentTextIcon className="w-5 h-5 text-muted-foreground" />
                    <div>
                      <p className="text-sm font-medium text-foreground">{item.title}</p>
                      {item.description && <p className="text-xs text-muted-foreground">{item.description}</p>}
                      <p className="text-xs text-muted-foreground">v{item.version} · {item.filename}</p>
                    </div>
                  </div>
                  <div className="flex items-center gap-2">
                    <button onClick={() => handleDownload(item.id)} className="p-1.5 text-muted-foreground hover:text-foreground" title="Download">
                      <ArrowDownTrayIcon className="w-4 h-4" />
                    </button>
                    <button onClick={() => handleDeactivate(item.id)} className="p-1.5 text-muted-foreground hover:text-destructive" title="Retire">
                      <TrashIcon className="w-4 h-4" />
                    </button>
                  </div>
                </div>
              ))}
            </div>
          )}
        </div>
      </div>
    </PageWrapper>
  );
}
