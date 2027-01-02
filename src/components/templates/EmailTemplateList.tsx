'use client';

import React, { useCallback, useEffect, useMemo, useState } from 'react';
import {
  EMAIL_TEMPLATE_KINDS,
  EMAIL_TEMPLATE_KIND_LABELS,
  EmailTemplate,
  EmailTemplateKind,
} from '@/types/emailTemplate';
import { emailTemplateService } from '@/services/emailTemplateService';
import { summarizeClauses } from '@/app/(app)/admin/email-templates/library';
import { useToast } from '@/components/Toast';
import ErrorState from '@/components/ErrorState';
import { MagnifyingGlassIcon, PencilIcon, ClockIcon } from '@heroicons/react/24/outline';

interface KindRow {
  kind: EmailTemplateKind;
  active: EmailTemplate | null;
  draft: EmailTemplate | null;
  lastUpdatedAt: string | null;
  lastUpdatedBy: string | null;
}

interface EmailTemplateListProps {
  /** Opens the editor on this kind, seeded from the revision passed (the draft if one exists,
   *  otherwise the active revision — never blank, since kinds are fixed and every one ships with
   *  a default). */
  onEdit: (kind: EmailTemplateKind, template: EmailTemplate | null) => void;
  onHistory: (kind: EmailTemplateKind) => void;
  refreshKey?: number;
}

function rowFor(kind: EmailTemplateKind, revisions: EmailTemplate[]): KindRow {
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

const EmailTemplateList: React.FC<EmailTemplateListProps> = ({ onEdit, onHistory, refreshKey }) => {
  const { toast } = useToast();
  const [rows, setRows] = useState<KindRow[]>([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const [search, setSearch] = useState('');

  const fetchAll = useCallback(async () => {
    setLoading(true);
    setError(null);
    try {
      const results = await Promise.all(
        EMAIL_TEMPLATE_KINDS.map((kind) =>
          emailTemplateService.listTemplates(kind).then((revisions) => rowFor(kind, revisions))
        )
      );
      setRows(results);
    } catch {
      setError('Failed to load email templates');
      toast('Failed to load email templates', 'error');
    } finally {
      setLoading(false);
    }
  }, [toast]);

  useEffect(() => {
    void fetchAll();
  }, [fetchAll, refreshKey]);

  const filtered = useMemo(() => {
    const q = search.trim().toLowerCase();
    if (!q) return rows;
    return rows.filter((r) => EMAIL_TEMPLATE_KIND_LABELS[r.kind].toLowerCase().includes(q));
  }, [rows, search]);

  const TableSkeleton = () => (
    <div className="enterprise-card p-6 animate-pulse">
      <div className="h-11 w-full loading-shimmer rounded-t-control mb-px" />
      {Array.from({ length: 8 }).map((_, i) => (
        <div key={i} className="h-14 w-full loading-shimmer mb-px" />
      ))}
      <div className="h-14 w-full loading-shimmer rounded-b-control" />
    </div>
  );

  if (loading) return <TableSkeleton />;
  if (error && rows.length === 0) return <ErrorState title="Failed to load email templates" message={error} onRetry={fetchAll} />;

  return (
    <div className="space-y-6">
      <div className="enterprise-card p-6">
        <div className="flex items-center justify-between mb-5">
          <div>
            <h3 className="text-[1.0625rem] font-bold text-foreground">All email templates</h3>
            <p className="text-[0.8125rem] text-muted-foreground mt-0.5">
              Each row has one active version at a time
            </p>
          </div>
          <span className="text-xs text-muted-foreground font-medium">{rows.length} kinds</span>
        </div>

        <div className="relative mb-5 max-w-sm">
          <MagnifyingGlassIcon className="absolute left-3 top-1/2 -translate-y-1/2 h-4 w-4 text-muted-foreground" />
          <input
            type="text"
            placeholder="Search by kind…"
            aria-label="Search email templates by kind"
            value={search}
            onChange={(e) => setSearch(e.target.value)}
            className="w-full pl-9 pr-3 py-2 text-sm border border-border rounded-control bg-background text-foreground focus:outline-none focus:ring-2 focus:ring-primary/20 focus:border-primary transition-colors"
          />
        </div>

        <div className="overflow-x-auto -mx-6">
          <table className="w-full border-collapse">
            <thead>
              <tr>
                <th className="text-left px-6 py-3 text-[0.6875rem] font-bold text-muted-foreground uppercase tracking-wider border-b border-border bg-background">Email kind</th>
                <th className="text-left px-4 py-3 text-[0.6875rem] font-bold text-muted-foreground uppercase tracking-wider border-b border-border bg-background">Active version</th>
                <th className="text-left px-4 py-3 text-[0.6875rem] font-bold text-muted-foreground uppercase tracking-wider border-b border-border bg-background">Last updated</th>
                <th className="text-left px-4 py-3 text-[0.6875rem] font-bold text-muted-foreground uppercase tracking-wider border-b border-border bg-background">Updated by</th>
                <th className="text-left px-4 py-3 text-[0.6875rem] font-bold text-muted-foreground uppercase tracking-wider border-b border-border bg-background" />
              </tr>
            </thead>
            <tbody>
              {filtered.map((row) => (
                <tr key={row.kind} className="group hover:bg-surface-navy transition-colors">
                  <td className="px-6 py-3.5 border-b border-border last:border-b-0">
                    <div className="text-sm font-semibold text-foreground">{EMAIL_TEMPLATE_KIND_LABELS[row.kind]}</div>
                    {row.active && (
                      <div className="text-xs text-muted-foreground mt-0.5">
                        {summarizeClauses(row.active.clauses) || 'Plain copy, no branching'}
                      </div>
                    )}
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
                        aria-label={`Edit ${EMAIL_TEMPLATE_KIND_LABELS[row.kind]}`}
                        title="Edit"
                      >
                        <PencilIcon className="h-3.5 w-3.5" />
                      </button>
                      <button
                        onClick={() => onHistory(row.kind)}
                        className="w-8 h-8 inline-flex items-center justify-center rounded-control border border-border bg-card text-muted-foreground hover:border-primary hover:text-primary hover:bg-surface-navy transition-all"
                        aria-label={`Version history for ${EMAIL_TEMPLATE_KIND_LABELS[row.kind]}`}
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
        <b className="text-foreground">Kinds are fixed, not user-created.</b> Each row maps to one
        existing notification the product already sends — there is no &ldquo;add new
        template&rdquo; here, only &ldquo;change what this one says.&rdquo; A kind with a{' '}
        <span className="inline-flex items-center px-2 py-0.5 rounded-full text-xs font-bold bg-surface-gold text-accent-gold-on-tint align-middle">Draft</span>{' '}
        chip has unsaved changes sitting alongside its active version — candidates and staff keep
        receiving the active one until someone activates the draft.
      </div>
    </div>
  );
};

export default EmailTemplateList;
