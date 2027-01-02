'use client';

import React, { useCallback, useEffect, useState } from 'react';
import { CONTRACT_DOCUMENT_KIND_LABELS, ContractDocumentKind, ContractTemplate } from '@/types/contractTemplate';
import { contractTemplateService } from '@/services/contractTemplateService';
import { useToast } from '@/components/Toast';
import ErrorState from '@/components/ErrorState';
import { ArrowLeftIcon } from '@heroicons/react/24/outline';

interface ContractTemplateHistoryProps {
  documentKind: ContractDocumentKind;
  onBack: () => void;
  /** Loads this revision's clauses into the editor as the start of a new draft — reverting never
   *  rewrites history, it only seeds what gets saved next. */
  onOpen: (template: ContractTemplate) => void;
  /** Revisions changed (an activation happened) — let the caller refresh anything depending on it. */
  onChanged: () => void;
}

const ContractTemplateHistory: React.FC<ContractTemplateHistoryProps> = ({ documentKind, onBack, onOpen, onChanged }) => {
  const { toast } = useToast();
  const [revisions, setRevisions] = useState<ContractTemplate[]>([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const [activatingId, setActivatingId] = useState<string | null>(null);

  const fetchAll = useCallback(async () => {
    setLoading(true);
    setError(null);
    try {
      const results = await contractTemplateService.listTemplates(documentKind);
      setRevisions([...results].sort((a, b) => (b.versionNumber ?? 0) - (a.versionNumber ?? 0)));
    } catch {
      setError('Failed to load version history');
    } finally {
      setLoading(false);
    }
  }, [documentKind]);

  useEffect(() => {
    void fetchAll();
  }, [fetchAll]);

  const handleActivate = async (template: ContractTemplate) => {
    if (!template.id) return;
    setActivatingId(template.id);
    try {
      await contractTemplateService.activateTemplate(template.id);
      toast(`v${template.versionNumber} activated`, 'success');
      await fetchAll();
      onChanged();
    } catch (err) {
      toast(err instanceof Error ? err.message : 'Failed to activate', 'error');
    } finally {
      setActivatingId(null);
    }
  };

  return (
    <div className="space-y-6">
      <div className="enterprise-card px-6 py-4">
        <div className="flex items-center gap-3">
          <button
            onClick={onBack}
            className="w-9 h-9 inline-flex items-center justify-center rounded-control border border-border bg-card text-muted-foreground hover:border-primary hover:text-primary hover:bg-surface-navy transition-all"
            title="Back"
            aria-label="Back"
          >
            <ArrowLeftIcon className="h-4 w-4" />
          </button>
          <div>
            <h3 className="text-[1.0625rem] font-bold text-foreground">Version history — {CONTRACT_DOCUMENT_KIND_LABELS[documentKind]}</h3>
            <p className="text-xs text-muted-foreground">
              Every activation, and who made it. Reverting opens that version in the editor as a new draft — it does not rewrite history.
            </p>
          </div>
        </div>
      </div>

      {loading ? (
        <div className="enterprise-card p-6 animate-pulse">
          {Array.from({ length: 4 }).map((_, i) => (
            <div key={i} className="h-14 w-full loading-shimmer mb-px" />
          ))}
        </div>
      ) : error && revisions.length === 0 ? (
        <ErrorState title="Failed to load version history" message={error} onRetry={fetchAll} />
      ) : revisions.length === 0 ? (
        <div className="enterprise-card p-10 text-center text-sm text-muted-foreground">
          No revisions saved for this kind yet.
        </div>
      ) : (
        <div className="enterprise-card p-6">
          <div className="overflow-x-auto -mx-6">
            <table className="w-full border-collapse">
              <thead>
                <tr>
                  <th className="text-left px-6 py-3 text-[0.6875rem] font-bold text-muted-foreground uppercase tracking-wider border-b border-border bg-background">Version</th>
                  <th className="text-left px-4 py-3 text-[0.6875rem] font-bold text-muted-foreground uppercase tracking-wider border-b border-border bg-background">Status</th>
                  <th className="text-left px-4 py-3 text-[0.6875rem] font-bold text-muted-foreground uppercase tracking-wider border-b border-border bg-background">Created by</th>
                  <th className="text-left px-4 py-3 text-[0.6875rem] font-bold text-muted-foreground uppercase tracking-wider border-b border-border bg-background">Created on</th>
                  <th className="text-left px-4 py-3 text-[0.6875rem] font-bold text-muted-foreground uppercase tracking-wider border-b border-border bg-background" />
                </tr>
              </thead>
              <tbody>
                {revisions.map((revision) => (
                  <tr key={revision.id} className={revision.isActive ? 'bg-success-bg/30' : 'hover:bg-surface-navy transition-colors'}>
                    <td className="px-6 py-3.5 text-sm font-mono font-semibold text-foreground border-b border-border last:border-b-0">
                      v{revision.versionNumber}
                    </td>
                    <td className="px-4 py-3.5 border-b border-border last:border-b-0">
                      {revision.isActive ? (
                        <span className="inline-flex items-center gap-1.5 px-2.5 py-0.5 rounded-full text-xs font-bold bg-success-bg text-success-on-tint">Active</span>
                      ) : (
                        <span className="inline-flex items-center gap-1.5 px-2.5 py-0.5 rounded-full text-xs font-bold bg-surface-navy text-muted-foreground">Superseded</span>
                      )}
                    </td>
                    <td className="px-4 py-3.5 text-sm text-foreground border-b border-border last:border-b-0">{revision.createdBy ?? '—'}</td>
                    <td className="px-4 py-3.5 text-sm font-mono text-foreground border-b border-border last:border-b-0">
                      {revision.createdAt
                        ? new Date(revision.createdAt).toLocaleString('en-GB', { day: 'numeric', month: 'short', year: 'numeric', hour: '2-digit', minute: '2-digit' })
                        : '—'}
                    </td>
                    <td className="px-4 py-3.5 border-b border-border last:border-b-0">
                      <div className="flex items-center gap-2">
                        <button
                          onClick={() => onOpen(revision)}
                          className="px-3 py-1.5 text-xs font-bold border border-border rounded-control text-muted-foreground hover:border-primary hover:text-primary hover:bg-surface-navy transition-all"
                        >
                          {revision.isActive ? 'View' : 'Open'}
                        </button>
                        {!revision.isActive && (
                          <button
                            onClick={() => handleActivate(revision)}
                            disabled={activatingId === revision.id}
                            className="px-3 py-1.5 text-xs font-bold border border-border rounded-control text-muted-foreground hover:border-primary hover:text-primary hover:bg-surface-navy transition-all disabled:opacity-50"
                          >
                            {activatingId === revision.id ? 'Activating…' : 'Activate this'}
                          </button>
                        )}
                      </div>
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        </div>
      )}
    </div>
  );
};

export default ContractTemplateHistory;
