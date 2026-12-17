'use client';

import React, { useCallback, useEffect, useState } from 'react';
import { documentLibraryService } from '@/services/documentLibraryService';
import { DocumentLibraryCategory, DocumentLibraryItem } from '@/types/documentLibrary';
import FileUploadDropzone from './FileUploadDropzone';

interface DocumentLibraryPickerProps {
  category: DocumentLibraryCategory;
  /** The currently chosen library item's id, if any. */
  value?: string | null;
  onChange: (documentId: string | null) => void;
  label?: string;
}

/**
 * Two-tab attach control — "Choose from library" or "Upload new" — register item #56. Built
 * generically (category-parameterized) so a second consumer can reuse it without a rebuild, even
 * though the first wired-up consumer ({@code InterviewScheduler}) only uses it for one category.
 */
export default function DocumentLibraryPicker({ category, value, onChange, label = 'Document' }: DocumentLibraryPickerProps) {
  const [tab, setTab] = useState<'library' | 'upload'>('library');
  const [items, setItems] = useState<DocumentLibraryItem[]>([]);
  const [loading, setLoading] = useState(true);
  const [uploadTitle, setUploadTitle] = useState('');
  const [uploading, setUploading] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const load = useCallback(async () => {
    setLoading(true);
    try {
      setItems(await documentLibraryService.getAll(category));
    } catch {
      setItems([]);
    } finally {
      setLoading(false);
    }
  }, [category]);

  useEffect(() => {
    load();
  }, [load]);

  const selected = items.find((item) => item.id === value) || null;

  const handleUpload = async (file: File) => {
    if (!uploadTitle.trim()) {
      setError('A title is required before uploading');
      return;
    }
    setUploading(true);
    setError(null);
    try {
      const saved = await documentLibraryService.upload(uploadTitle, undefined, category, file);
      setItems((prev) => [saved, ...prev]);
      onChange(saved.id);
      setTab('library');
      setUploadTitle('');
    } catch {
      setError('Failed to upload document');
    } finally {
      setUploading(false);
    }
  };

  return (
    <div>
      <label className="block text-xs font-semibold text-muted-foreground uppercase tracking-[0.05em] mb-1.5">
        {label}
      </label>

      <div className="flex gap-2 mb-3">
        <button
          type="button"
          onClick={() => setTab('library')}
          className={`px-3 py-1.5 text-xs font-medium rounded-full transition-colors ${
            tab === 'library' ? 'bg-cta text-cta-foreground' : 'border border-border text-muted-foreground hover:bg-accent'
          }`}
        >
          Choose from library
        </button>
        <button
          type="button"
          onClick={() => setTab('upload')}
          className={`px-3 py-1.5 text-xs font-medium rounded-full transition-colors ${
            tab === 'upload' ? 'bg-cta text-cta-foreground' : 'border border-border text-muted-foreground hover:bg-accent'
          }`}
        >
          Upload new
        </button>
        {selected && (
          <span className="ml-auto text-xs text-muted-foreground self-center">
            Selected: {selected.title}{' '}
            <button type="button" onClick={() => onChange(null)} className="text-destructive hover:underline">
              Clear
            </button>
          </span>
        )}
      </div>

      {error && <p className="text-xs text-destructive mb-2">{error}</p>}

      {tab === 'library' ? (
        loading ? (
          <p className="text-sm text-muted-foreground">Loading…</p>
        ) : items.length === 0 ? (
          <p className="text-sm text-muted-foreground">Nothing in the library yet — upload one below.</p>
        ) : (
          <div className="space-y-1.5 max-h-48 overflow-y-auto">
            {items.map((item) => (
              <button
                type="button"
                key={item.id}
                onClick={() => onChange(item.id)}
                className={`w-full text-left px-3 py-2 rounded-control border text-sm transition-colors ${
                  value === item.id ? 'border-cta bg-cta/10' : 'border-border hover:border-muted-foreground'
                }`}
              >
                <span className="font-medium text-foreground">{item.title}</span>
                <span className="ml-2 text-xs text-muted-foreground">v{item.version}</span>
              </button>
            ))}
          </div>
        )
      ) : (
        <div className="space-y-2">
          <input
            type="text"
            value={uploadTitle}
            onChange={(e) => setUploadTitle(e.target.value)}
            placeholder="Document title"
            className="w-full px-3 py-2 border border-border rounded-control text-sm"
          />
          <FileUploadDropzone
            onFileSelect={handleUpload}
            selectedFile={null}
            onClear={() => {}}
            uploading={uploading}
          />
        </div>
      )}
    </div>
  );
}
