'use client';

import React, { useCallback, useEffect, useState } from 'react';
import {
  CONTRACT_DOCUMENT_KINDS,
  CONTRACT_DOCUMENT_KIND_LABELS,
  ContractDocumentKind,
  ContractTemplate,
} from '@/types/contractTemplate';
import { contractTemplateService } from '@/services/contractTemplateService';
import { useToast } from '@/components/Toast';
import ErrorState from '@/components/ErrorState';
import { PencilIcon, ClockIcon } from '@heroicons/react/24/outline';

interface KindRow {
  kind: ContractDocumentKind;
  active: ContractTemplate | null;
  draft: ContractTemplate | null;
  lastUpdatedAt: string | null;
  lastUpdatedBy: string | null;
}

interface ContractTemplateListProps {
  /** Opens the editor on this kind, seeded from the revision passed (the draft if one exists,
   *  otherwise the active revision — never blank, since every kind ships with a real default). */
  onEdit: (kind: ContractDocumentKind, template: ContractTemplate | null) => void;
  onHistory: (kind: ContractDocumentKind) => void;
  refreshKey?: number;
}

function rowFor(kind: ContractDocumentKind, revisions: ContractTemplate[]): KindRow {
  const active = revisions.find((r) => r.isActive) ?? null;
  const sorted = [...revisions].sort((a, b) => (b.versionNumber ?? 0) - (a.versionNumber ?? 0));
  const newest = sorted[0] ?? null;
  const draft = newest && !newest.isActive && (newest.versionNumber ?? 0) > (active?.versionNumber ?? -1)
    ? newest
    : null;

  return {
    kind,
    active,
    draft,
    lastUpdatedAt: newest?.createdAt ?? null,
    lastUpdatedBy: newest?.createdBy ?? null,
  };
}

const ContractTemplateList: React.FC<ContractTemplateListProps> = ({ onEdit, onHistory, refreshKey }) => {
  const { toast } = useToast();
  const [rows, setRows] = useState<KindRow[]>([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);

  const fetchAll = useCallback(async () => {
    setLoading(true);
    setError(null);
    try {
      const results = await Promise.all(
        CONTRACT_DOCUMENT_KINDS.map((kind) =>
          contractTemplateService.listTemplates(kind).then((revisions) => rowFor(kind, revisions))
        )
      );
      setRows(results);
    } catch {
      setError('Failed to load contract templates');
      toast('Failed to load contract templates', 'error');
    } finally {
      setLoading(false);
    }
  }, [toast]);

  useEffect(() => {
    void fetchAll();
  }, [fetchAll, refreshKey]);

  const TableSkeleton = () => (
    <div className="enterprise-card p-6 animate-pulse">
      <div className="h-11 w-full loading-shimmer rounded-t-control mb-px" />
      {Array.from({ length: 4 }).map((_, i) => (
        <div key={i} className="h-14 w-full loading-shimmer mb-px" />
      ))}
      <div className="h-14 w-full loading-shimmer rounded-b-control" />
    </div>
  );

  if (loading) return <TableSkeleton />;
  if (error && rows.length === 0) return <ErrorState title="Failed to load contract templates" message={error} onRetry={fetchAll} />;

  return (
    <div className="space-y-6">
      <div className="enterprise-card p-6">
        <div className="flex items-center justify-between mb-5">
          <div>
            <h3 className="text-[1.0625rem] font-bold text-foreground">Contract templates</h3>
            <p className="text-[0.8125rem] text-muted-foreground mt-0.5">
              The clause library behind offer letters and service contracts — one active version per kind
            </p>
          </div>
          <span className="text-xs text-muted-foreground font-medium">{rows.length} kinds</span>
        </div>

        <div className="overflow-x-auto -mx-6">
          <table className="w-full border-collapse">
            <thead>
              <tr>
                <th className="text-left px-6 py-3 text-[0.6875rem] font-bold text-muted-foreground uppercase tracking-wider border-b border-border bg-background">Document kind</th>
                <th className="text-left px-4 py-3 text-[0.6875rem] font-bold text-muted-foreground uppercase tracking-wider border-b border-border bg-background">Active version</th>
                <th className="text-left px-4 py-3 text-[0.6875rem] font-bold text-muted-foreground uppercase tracking-wider border-b border-border bg-background">Last updated</th>
                <th className="text-left px-4 py-3 text-[0.6875rem] font-bold text-muted-foreground uppercase tracking-wider border-b border-border bg-background">Updated by</th>
                <th className="text-left px-4 py-3 text-[0.6875rem] font-bold text-muted-foreground uppercase tracking-wider border-b border-border bg-background" />
              </tr>
            </thead>
            <tbody>
              {rows.map((row) => (
                <tr key={row.kind} className="group hover:bg-surface-navy transition-colors">
                  <td className="px-6 py-3.5 text-sm font-semibold text-foreground border-b border-border last:border-b-0">
                    {CONTRACT_DOCUMENT_KIND_LABELS[row.kind]}
                  </td>
                  <td className="px-4 py-3.5 border-b border-border last:border-b-0">
                    {row.active ? (
                      <span className="inline-flex items-center gap-1.5 px-2.5 py-0.5 rounded-full text-xs font-bold bg-success-bg text-success-on-tint">
                        <span className="w-1.5 h-1.5 rounded-full bg-current" />
                        v{row.active.versionNumber} · Active
                      </span>
                    ) : (
                      <span className="inline-flex items-center gap-1.5 px-2.5 py-0.5 rounded-full text-xs font-bold bg-surface-navy text-muted-foreground">
                        No active version
                      </span>
                    )}
                    {row.draft && (
                      <span className="inline-flex items-center gap-1.5 ml-1.5 px-2.5 py-0.5 rounded-full text-xs font-bold bg-surface-gold text-accent-gold-on-tint">
                        Draft v{row.draft.versionNumber}
                      </span>
                    )}
                  </td>
                  <td className="px-4 py-3.5 text-sm text-foreground border-b border-border last:border-b-0">
                    {row.lastUpdatedAt
                      ? new Date(row.lastUpdatedAt).toLocaleDateString('en-GB', { day: 'numeric', month: 'short', year: 'numeric' })
                      : '—'}
                  </td>
                  <td className="px-4 py-3.5 text-sm text-foreground border-b border-border last:border-b-0">
                    {row.lastUpdatedBy ?? '—'}
                  </td>
                  <td className="px-4 py-3.5 border-b border-border last:border-b-0">
                    <div className="flex items-center gap-1.5">
                      <button
                        onClick={() => onEdit(row.kind, row.draft ?? row.active)}
                        className="w-8 h-8 inline-flex items-center justify-center rounded-control border border-border bg-card text-muted-foreground hover:border-primary hover:text-primary hover:bg-surface-navy transition-all"
                        aria-label={`Edit ${CONTRACT_DOCUMENT_KIND_LABELS[row.kind]}`}
                        title="Edit"
                      >
                        <PencilIcon className="h-3.5 w-3.5" />
                      </button>
                      <button
                        onClick={() => onHistory(row.kind)}
                        className="w-8 h-8 inline-flex items-center justify-center rounded-control border border-border bg-card text-muted-foreground hover:border-primary hover:text-primary hover:bg-surface-navy transition-all"
                        aria-label={`Version history for ${CONTRACT_DOCUMENT_KIND_LABELS[row.kind]}`}
                        title="Version history"
                      >
                        <ClockIcon className="h-3.5 w-3.5" />
                      </button>
                    </div>
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      </div>

      <div className="enterprise-card px-5 py-4 text-[0.8125rem] leading-relaxed text-muted-foreground">
        <b className="text-foreground">Document kinds are fixed, not user-created.</b> Each row
        maps to one of the four real IDC document shapes — there is no &ldquo;add new
        template&rdquo; here, only &ldquo;change what this one says.&rdquo; A kind with a{' '}
        <span className="inline-flex items-center px-2 py-0.5 rounded-full text-xs font-bold bg-surface-gold text-accent-gold-on-tint align-middle">Draft</span>{' '}
        chip has unsaved changes sitting alongside its active version — new offers keep using the
        active one until someone activates the draft.
      </div>
    </div>
  );
};

export default ContractTemplateList;
