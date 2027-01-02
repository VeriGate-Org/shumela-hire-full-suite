'use client';

import React, { useEffect, useState } from 'react';
import {
  ASR_CLAUSE_CONDITION_KEY,
  CONTRACT_DOCUMENT_KIND_LABELS,
  CONTRACT_MERGE_FIELDS,
  ContractClause,
  ContractDocumentKind,
  ContractTemplate,
  OfferSummary,
} from '@/types/contractTemplate';
import {
  addClause,
  cloneClauses,
  moveClause,
  removeClauseAt,
  updateClauseAt,
} from '@/app/(app)/admin/contract-templates/library';
import { contractTemplateService } from '@/services/contractTemplateService';
import { useToast } from '@/components/Toast';
import Modal from '@/components/Modal';
import {
  ArrowLeftIcon,
  ArrowUpIcon,
  ArrowDownIcon,
  TrashIcon,
  EyeIcon,
  MagnifyingGlassIcon,
} from '@heroicons/react/24/outline';

interface ContractTemplateEditorProps {
  documentKind: ContractDocumentKind;
  /** The revision to start editing from — the draft if one exists, otherwise the active one.
   *  Null means nothing has ever been saved for this kind from this screen yet. */
  template: ContractTemplate | null;
  onSaved: () => void;
  onCancel: () => void;
}

const inputClass = 'w-full px-3 py-2 text-sm border border-border rounded-control bg-background '
  + 'text-foreground focus:outline-none focus:ring-2 focus:ring-primary/20 focus:border-primary transition-colors';

const ContractTemplateEditor: React.FC<ContractTemplateEditorProps> = ({ documentKind, template, onSaved, onCancel }) => {
  const { toast } = useToast();
  const [clauses, setClauses] = useState<ContractClause[]>([]);
  const [baseVersion] = useState<number | undefined>(template?.versionNumber);
  const [savedId, setSavedId] = useState<string | undefined>(template?.isActive === false ? template.id : undefined);
  const [savedVersion, setSavedVersion] = useState<number | undefined>(template?.versionNumber);
  const [saving, setSaving] = useState(false);
  const [activating, setActivating] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const [previewOpen, setPreviewOpen] = useState(false);
  const [offerQuery, setOfferQuery] = useState('');
  const [offerResults, setOfferResults] = useState<OfferSummary[]>([]);
  const [searching, setSearching] = useState(false);
  const [previewingOfferId, setPreviewingOfferId] = useState<string | null>(null);
  const [previewError, setPreviewError] = useState<string | null>(null);

  useEffect(() => {
    setClauses(cloneClauses(template?.clauses ?? []));
    setSavedId(template?.isActive === false ? template.id : undefined);
    setSavedVersion(template?.versionNumber);
    setError(null);
    // documentKind/template identity changes only when the parent navigates to a different row —
    // this intentionally does not re-run on every parent re-render.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [documentKind, template?.id]);

  const patch = (index: number, value: Partial<ContractClause>) => setClauses((c) => updateClauseAt(c, index, value));

  const save = async (): Promise<ContractTemplate | null> => {
    setError(null);
    setSaving(true);
    try {
      const created = await contractTemplateService.createTemplate(documentKind, clauses);
      setSavedId(created.id);
      setSavedVersion(created.versionNumber);
      toast(`Saved as draft v${created.versionNumber}`, 'success');
      return created;
    } catch (err) {
      const message = err instanceof Error ? err.message : 'Failed to save';
      setError(message);
      toast(message, 'error');
      return null;
    } finally {
      setSaving(false);
    }
  };

  const handleSaveDraft = async () => {
    await save();
  };

  const handleActivate = async () => {
    setActivating(true);
    try {
      const target = savedId ? { id: savedId } : await save();
      if (!target?.id) return;
      await contractTemplateService.activateTemplate(target.id);
      toast(`v${savedVersion ?? ''} activated`, 'success');
      onSaved();
    } catch (err) {
      const message = err instanceof Error ? err.message : 'Failed to activate';
      setError(message);
      toast(message, 'error');
    } finally {
      setActivating(false);
    }
  };

  const runOfferSearch = async (query: string) => {
    setSearching(true);
    try {
      setOfferResults(await contractTemplateService.searchOffers(query));
    } finally {
      setSearching(false);
    }
  };

  const openPreview = () => {
    setPreviewOpen(true);
    setPreviewError(null);
    void runOfferSearch('');
  };

  const handlePreviewAgainst = async (offer: OfferSummary) => {
    setPreviewingOfferId(offer.id);
    setPreviewError(null);
    try {
      const blob = await contractTemplateService.previewDraft({ documentKind, clauses, offerId: offer.id });
      const url = window.URL.createObjectURL(blob);
      window.open(url, '_blank');
      setPreviewOpen(false);
    } catch (err) {
      setPreviewError(err instanceof Error ? err.message : 'Failed to render preview');
    } finally {
      setPreviewingOfferId(null);
    }
  };

  return (
    <div className="space-y-6">
      {error && (
        <div className="bg-error-bg border border-error/30 rounded-card p-4 text-sm text-error-on-tint">
          {error}
        </div>
      )}

      <div className="enterprise-card px-6 py-4">
        <div className="flex items-center gap-3">
          <button
            onClick={onCancel}
            className="w-9 h-9 inline-flex items-center justify-center rounded-control border border-border bg-card text-muted-foreground hover:border-primary hover:text-primary hover:bg-surface-navy transition-all"
            title="Back to list"
            aria-label="Back to list"
          >
            <ArrowLeftIcon className="h-4 w-4" />
          </button>
          <div>
            <h3 className="text-[1.0625rem] font-bold text-foreground">{CONTRACT_DOCUMENT_KIND_LABELS[documentKind]}</h3>
            <p className="text-xs text-muted-foreground">
              {savedId
                ? `Editing draft v${savedVersion}${savedVersion !== baseVersion && baseVersion ? ` · based on v${baseVersion}` : ''}`
                : baseVersion
                  ? `Editing — saving creates v${baseVersion + 1}`
                  : 'No saved revision yet for this kind — build the first one below'}
            </p>
          </div>
        </div>
      </div>

      <div className="space-y-4">
        {clauses.map((clause, index) => (
          <div key={index} className="enterprise-card p-5">
            <div className="flex items-center gap-2 mb-4">
              <div className="flex flex-col gap-0.5">
                <button
                  onClick={() => setClauses((c) => moveClause(c, index, -1))}
                  disabled={index === 0}
                  className="w-6 h-5 inline-flex items-center justify-center rounded text-muted-foreground hover:text-primary hover:bg-surface-navy disabled:opacity-30 transition-colors"
                  aria-label="Move clause up"
                >
                  <ArrowUpIcon className="h-3 w-3" />
                </button>
                <button
                  onClick={() => setClauses((c) => moveClause(c, index, 1))}
                  disabled={index === clauses.length - 1}
                  className="w-6 h-5 inline-flex items-center justify-center rounded text-muted-foreground hover:text-primary hover:bg-surface-navy disabled:opacity-30 transition-colors"
                  aria-label="Move clause down"
                >
                  <ArrowDownIcon className="h-3 w-3" />
                </button>
              </div>
              <input
                type="text"
                value={clause.clauseNumber}
                onChange={(e) => patch(index, { clauseNumber: e.target.value })}
                placeholder="No."
                aria-label="Clause number"
                className="w-16 px-2 py-1.5 text-sm font-mono font-semibold border border-border rounded-control bg-background text-foreground text-center"
              />
              <div className="flex-1" />
              <label className="flex items-center gap-1.5 text-xs text-muted-foreground cursor-pointer select-none">
                <input
                  type="checkbox"
                  checked={clause.conditional}
                  onChange={(e) => patch(index, { conditional: e.target.checked, conditionKey: e.target.checked ? clause.conditionKey : null })}
                  className="w-3.5 h-3.5 rounded"
                />
                Conditional
              </label>
              {clause.conditional && (
                <select
                  value={clause.conditionKey === ASR_CLAUSE_CONDITION_KEY ? ASR_CLAUSE_CONDITION_KEY : (clause.conditionKey ? 'OTHER' : '')}
                  onChange={(e) => patch(index, { conditionKey: e.target.value === 'OTHER' ? '' : e.target.value || null })}
                  aria-label="Condition key"
                  className="px-2 py-1 text-xs border border-border rounded-control bg-background text-foreground"
                >
                  <option value="">Choose a condition…</option>
                  <option value={ASR_CLAUSE_CONDITION_KEY}>ASR_CLAUSE — annual salary review</option>
                  <option value="OTHER">Other (type a key)…</option>
                </select>
              )}
              {clause.conditional && clause.conditionKey !== null && clause.conditionKey !== ASR_CLAUSE_CONDITION_KEY && (
                <input
                  type="text"
                  value={clause.conditionKey ?? ''}
                  onChange={(e) => patch(index, { conditionKey: e.target.value })}
                  placeholder="Condition key"
                  aria-label="Custom condition key"
                  className="px-2 py-1 text-xs border border-border rounded-control bg-background text-foreground w-40"
                />
              )}
              <button
                onClick={() => setClauses((c) => removeClauseAt(c, index))}
                className="w-7 h-7 inline-flex items-center justify-center rounded-control text-muted-foreground hover:text-error hover:bg-error-bg transition-colors"
                aria-label="Remove clause"
              >
                <TrashIcon className="h-3.5 w-3.5" />
              </button>
            </div>

            <label className="block text-[0.6875rem] font-bold text-muted-foreground uppercase tracking-wider mb-1.5">
              Heading (optional)
            </label>
            <input
              type="text"
              value={clause.heading ?? ''}
              onChange={(e) => patch(index, { heading: e.target.value || null })}
              placeholder="No heading"
              className={`${inputClass} mb-3`}
            />

            <label className="block text-[0.6875rem] font-bold text-muted-foreground uppercase tracking-wider mb-1.5">
              Body
            </label>
            {/*
              Plain textarea, deliberately not RichTextEditor: ContractPdfRenderer.clauseBody()
              word-wraps this text verbatim via PDFBox — any HTML markup would print literally in
              a signed legal document.
            */}
            <textarea
              value={clause.bodyTemplate ?? ''}
              onChange={(e) => patch(index, { bodyTemplate: e.target.value })}
              rows={4}
              placeholder="Clause text with {{mergeFields}}"
              className={`${inputClass} font-mono text-[0.8125rem] leading-relaxed resize-y`}
            />
          </div>
        ))}

        <button
          onClick={() => setClauses((c) => addClause(c))}
          className="inline-flex items-center gap-1.5 px-4 py-2 text-xs font-bold uppercase tracking-wider text-muted-foreground border border-border rounded-full hover:border-primary hover:text-primary hover:bg-surface-navy transition-all"
        >
          + Clause
        </button>
      </div>

      <div className="enterprise-card p-5">
        <h4 className="text-sm font-bold text-foreground mb-1">Merge fields</h4>
        <p className="text-xs text-muted-foreground mb-3">Resolved per offer at render time. Type the token directly into any clause body above.</p>
        <div className="flex flex-wrap gap-1.5">
          {CONTRACT_MERGE_FIELDS.map((key) => (
            <code key={key} className="px-2.5 py-1 rounded-control border border-border bg-card font-mono text-xs font-semibold text-primary">
              {`{{${key}}}`}
            </code>
          ))}
        </div>
      </div>

      <div className="flex items-center justify-between enterprise-card px-6 py-4">
        <button
          onClick={openPreview}
          className="inline-flex items-center gap-2 px-5 py-2.5 text-xs font-bold uppercase tracking-wider text-muted-foreground border-2 border-border rounded-full hover:border-primary hover:text-primary hover:bg-surface-navy transition-all"
        >
          <EyeIcon className="h-3.5 w-3.5" />
          Preview against a real offer
        </button>
        <div className="flex items-center gap-3">
          <button
            onClick={handleSaveDraft}
            disabled={saving || activating}
            className="inline-flex items-center gap-2 px-5 py-2.5 text-xs font-bold uppercase tracking-wider text-muted-foreground border-2 border-border rounded-full hover:border-primary hover:text-primary hover:bg-surface-navy transition-all disabled:opacity-50"
          >
            {saving ? 'Saving…' : 'Save draft'}
          </button>
          <button
            onClick={handleActivate}
            disabled={saving || activating}
            className="inline-flex items-center gap-2 px-6 py-2.5 text-xs font-extrabold uppercase tracking-wider bg-cta text-cta-foreground border-2 border-cta rounded-full hover:bg-cta-hover hover:border-cta-hover transition-all disabled:opacity-50"
          >
            {activating ? 'Activating…' : savedId ? `Activate v${savedVersion}` : 'Save & activate'}
          </button>
        </div>
      </div>

      <Modal
        open={previewOpen}
        onClose={() => setPreviewOpen(false)}
        title="Preview against a real offer"
        subtitle="Renders this draft's clauses into a real PDF — every other field still comes from the offer you pick."
      >
        {previewError && (
          <div className="bg-error-bg border border-error/30 rounded-card p-3 text-sm text-error-on-tint mb-4">
            {previewError}
          </div>
        )}

        <div className="relative mb-4">
          <MagnifyingGlassIcon className="absolute left-3 top-1/2 -translate-y-1/2 h-4 w-4 text-muted-foreground" />
          <input
            type="text"
            value={offerQuery}
            onChange={(e) => setOfferQuery(e.target.value)}
            onKeyDown={(e) => { if (e.key === 'Enter') void runOfferSearch(offerQuery); }}
            placeholder="Search offers by job title…"
            aria-label="Search offers"
            className="w-full pl-9 pr-3 py-2 text-sm border border-border rounded-control bg-background text-foreground focus:outline-none focus:ring-2 focus:ring-primary/20 focus:border-primary transition-colors"
          />
        </div>

        <div className="space-y-2 max-h-72 overflow-y-auto">
          {searching ? (
            <p className="text-sm text-muted-foreground text-center py-6">Searching…</p>
          ) : offerResults.length === 0 ? (
            <p className="text-sm text-muted-foreground text-center py-6">No offers found</p>
          ) : (
            offerResults.map((offer) => (
              <button
                key={offer.id}
                type="button"
                onClick={() => handlePreviewAgainst(offer)}
                disabled={previewingOfferId !== null}
                className="w-full flex items-center justify-between gap-3 p-3 bg-background rounded-control hover:bg-surface-navy transition-colors text-left disabled:opacity-50"
              >
                <div className="min-w-0">
                  <div className="text-sm font-semibold text-foreground">{offer.jobTitle}</div>
                  <div className="text-xs text-muted-foreground">
                    {offer.offerNumber}{offer.candidateName ? ` · ${offer.candidateName}` : ''}
                  </div>
                </div>
                <span className="text-xs font-bold text-primary shrink-0">
                  {previewingOfferId === offer.id ? 'Rendering…' : 'Preview →'}
                </span>
              </button>
            ))
          )}
        </div>
      </Modal>
    </div>
  );
};

export default ContractTemplateEditor;
