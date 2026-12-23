'use client';

import React, { useCallback, useEffect, useState } from 'react';
import { DocumentTextIcon, ArrowTopRightOnSquareIcon } from '@heroicons/react/24/outline';
import { documentLibraryService } from '@/services/documentLibraryService';
import { DocumentLibraryItem } from '@/types/documentLibrary';
import { useToast } from '@/components/Toast';

interface AttachedGuideLinkProps {
  /** The interview's interviewGuideDocumentId; nothing renders when absent. */
  documentId?: string | null;
  label?: string;
}

/**
 * The interview guide attached to an interview, where the panel actually is.
 *
 * <p>Register #56 let a guide be attached while scheduling and stored the id on the interview, but
 * nothing ever read it back for display — the only frontend references to
 * {@code interviewGuideDocumentId} were the two in InterviewScheduler that set it. So an
 * interviewer conducting the interview had no way to open the guide chosen for it, and the attach
 * step had no downstream effect at all. This is the read side.
 *
 * <p>Renders nothing when there is no attachment, or when the item cannot be fetched (deactivated
 * or deleted since it was attached) — a stale pointer should leave the form clean rather than show
 * a link that goes nowhere.
 */
export default function AttachedGuideLink({ documentId, label = 'Interview guide' }: AttachedGuideLinkProps) {
  const { toast } = useToast();
  const [item, setItem] = useState<DocumentLibraryItem | null>(null);
  const [opening, setOpening] = useState(false);

  const load = useCallback(async () => {
    if (!documentId) {
      setItem(null);
      return;
    }
    try {
      setItem(await documentLibraryService.getById(documentId));
    } catch {
      setItem(null);
    }
  }, [documentId]);

  useEffect(() => {
    void load();
  }, [load]);

  const open = async () => {
    if (!item) return;
    setOpening(true);
    try {
      // A signed URL, fetched on click rather than on render: they expire, so minting one for a
      // form the panel may sit on for an hour would hand them a dead link.
      window.open(await documentLibraryService.getDownloadUrl(item.id), '_blank');
    } catch {
      toast('Could not open the interview guide', 'error');
    } finally {
      setOpening(false);
    }
  };

  if (!item) return null;

  return (
    <div className="flex items-center gap-3 p-3 rounded-control border border-border bg-muted/40">
      <DocumentTextIcon className="w-5 h-5 flex-shrink-0 text-muted-foreground" />
      <div className="min-w-0 flex-1">
        <p className="text-[10px] font-semibold uppercase tracking-[0.05em] text-muted-foreground">{label}</p>
        <p className="text-sm font-medium text-foreground truncate">
          {item.title} <span className="font-normal text-muted-foreground">v{item.version}</span>
        </p>
      </div>
      <button
        type="button"
        onClick={open}
        disabled={opening}
        className="inline-flex items-center gap-1.5 text-sm font-medium text-link hover:text-link-hover disabled:opacity-50"
      >
        {opening ? 'Opening…' : 'Open'}
        <ArrowTopRightOnSquareIcon className="w-4 h-4" />
      </button>
    </div>
  );
}
