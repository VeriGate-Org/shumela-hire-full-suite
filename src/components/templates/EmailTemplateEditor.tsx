'use client';

import React, { useEffect, useState } from 'react';
import {
  EMAIL_CLAUSE_TYPE_LABELS,
  EMAIL_TEMPLATE_CONDITION_KEYS,
  EMAIL_TEMPLATE_FIELDS,
  EMAIL_TEMPLATE_KIND_LABELS,
  EmailClause,
  EmailClauseType,
  EmailTemplate,
  EmailTemplateKind,
} from '@/types/emailTemplate';
import {
  addClause,
  cloneClauses,
  moveClause,
  removeClauseAt,
  updateClauseAt,
  validateSubjectCoverage,
} from '@/app/(app)/admin/email-templates/library';
import { emailTemplateService } from '@/services/emailTemplateService';
import { useToast } from '@/components/Toast';
import RichTextEditor from '@/components/richtext/RichTextEditor';
import {
  ArrowLeftIcon,
  ArrowUpIcon,
  ArrowDownIcon,
  TrashIcon,
  EyeIcon,
} from '@heroicons/react/24/outline';

interface EmailTemplateEditorProps {
  kind: EmailTemplateKind;
  /** The revision to start editing from — the draft if one exists, otherwise the active one.
   *  Null means nothing has ever been saved for this kind from this screen yet. */
  template: EmailTemplate | null;
  onSaved: () => void;
  onCancel: () => void;
  onPreview: (clauses: EmailClause[]) => void;
}

const CLAUSE_BADGE_CLASSES: Record<EmailClauseType, string> = {
  SUBJECT: 'bg-surface-navy text-accent-navy',
  PARAGRAPH: 'bg-surface-teal text-accent-teal',
  DETAILS_BOX: 'bg-surface-gold text-accent-gold-on-tint',
  CTA_BUTTON: 'bg-surface-pink text-accent-pink',
};

const inputClass = 'w-full px-3 py-2 text-sm border border-border rounded-control bg-background '
  + 'text-foreground focus:outline-none focus:ring-2 focus:ring-primary/20 focus:border-primary transition-colors';

const EmailTemplateEditor: React.FC<EmailTemplateEditorProps> = ({ kind, template, onSaved, onCancel, onPreview }) => {
  const { toast } = useToast();
  const [clauses, setClauses] = useState<EmailClause[]>([]);
  const [baseVersion] = useState<number | undefined>(template?.versionNumber);
  const [savedId, setSavedId] = useState<string | undefined>(template?.isActive === false ? template.id : undefined);
  const [savedVersion, setSavedVersion] = useState<number | undefined>(template?.versionNumber);
  const [saving, setSaving] = useState(false);
  const [activating, setActivating] = useState(false);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    setClauses(cloneClauses(template?.clauses ?? []));
    setSavedId(template?.isActive === false ? template.id : undefined);
    setSavedVersion(template?.versionNumber);
    setError(null);
    // kind/template identity changes only when the parent navigates to a different row — this
    // intentionally does not re-run on every parent re-render.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [kind, template?.id]);

  const conditionOptions = EMAIL_TEMPLATE_CONDITION_KEYS[kind];
  const fieldsForKind = EMAIL_TEMPLATE_FIELDS[kind] ?? [];

  const patch = (index: number, value: Partial<EmailClause>) => setClauses((c) => updateClauseAt(c, index, value));

  const save = async (): Promise<EmailTemplate | null> => {
    const problem = validateSubjectCoverage(clauses);
    if (problem) {
      setError(problem);
      return null;
    }
    setError(null);
    setSaving(true);
    try {
      const created = await emailTemplateService.createTemplate(kind, clauses);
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
      await emailTemplateService.activateTemplate(target.id);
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

  const addNewClause = (type: EmailClauseType) => setClauses((c) => addClause(c, type));

  return (
    <div className="space-y-6">
      {error && (
        <div className="bg-error-bg border border-error/30 rounded-card p-4 text-sm text-error-on-tint">
          {error}
        </div>
      )}

      <div className="enterprise-card px-6 py-4">
        <div className="flex items-center justify-between">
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
              <h3 className="text-[1.0625rem] font-bold text-foreground">{EMAIL_TEMPLATE_KIND_LABELS[kind]}</h3>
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
              <span className={`inline-flex items-center px-2.5 py-0.5 rounded-full text-xs font-bold ${CLAUSE_BADGE_CLASSES[clause.clauseType]}`}>
                {EMAIL_CLAUSE_TYPE_LABELS[clause.clauseType]}
              </span>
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
                conditionOptions ? (
                  <select
                    value={clause.conditionKey ?? ''}
                    onChange={(e) => patch(index, { conditionKey: e.target.value })}
                    aria-label="Condition key"
                    className="px-2 py-1 text-xs border border-border rounded-control bg-background text-foreground"
                  >
                    <option value="">Choose a condition…</option>
                    {conditionOptions.map((o) => (
                      <option key={o.key} value={o.key}>{o.label}</option>
                    ))}
                  </select>
                ) : (
                  <input
                    type="text"
                    value={clause.conditionKey ?? ''}
                    onChange={(e) => patch(index, { conditionKey: e.target.value })}
                    placeholder="Condition key"
                    aria-label="Condition key"
                    className="px-2 py-1 text-xs border border-border rounded-control bg-background text-foreground w-40"
                  />
                )
              )}
              <button
                onClick={() => setClauses((c) => removeClauseAt(c, index))}
                className="w-7 h-7 inline-flex items-center justify-center rounded-control text-muted-foreground hover:text-error hover:bg-error-bg transition-colors"
                aria-label="Remove clause"
              >
                <TrashIcon className="h-3.5 w-3.5" />
              </button>
            </div>

            {(clause.clauseType === 'PARAGRAPH' || clause.clauseType === 'DETAILS_BOX') && (
              <div className="mb-3">
                <label className="block text-[0.6875rem] font-bold text-muted-foreground uppercase tracking-wider mb-1.5">
                  Heading (optional)
                </label>
                <input
                  type="text"
                  value={clause.heading ?? ''}
                  onChange={(e) => patch(index, { heading: e.target.value || null })}
                  placeholder="No heading"
                  className={inputClass}
                />
              </div>
            )}

            {clause.clauseType === 'SUBJECT' && (
              <input
                type="text"
                value={clause.bodyTemplate ?? ''}
                onChange={(e) => patch(index, { bodyTemplate: e.target.value })}
                placeholder="Subject line with {{mergeFields}}"
                className={inputClass}
              />
            )}

            {clause.clauseType === 'PARAGRAPH' && (
              <RichTextEditor
                value={clause.bodyTemplate ?? ''}
                onChange={(html) => patch(index, { bodyTemplate: html })}
                placeholder="Paragraph text with {{mergeFields}}"
              />
            )}

            {clause.clauseType === 'DETAILS_BOX' && (
              <div className="space-y-2">
                {clause.rows.map((row, rowIndex) => (
                  <div key={rowIndex} className="flex gap-2">
                    <input
                      type="text"
                      value={row.label}
                      onChange={(e) => {
                        const rows = clause.rows.map((r, i) => (i === rowIndex ? { ...r, label: e.target.value } : r));
                        patch(index, { rows });
                      }}
                      placeholder="Label"
                      className={`${inputClass} flex-none w-36`}
                    />
                    <input
                      type="text"
                      value={row.valueTemplate}
                      onChange={(e) => {
                        const rows = clause.rows.map((r, i) => (i === rowIndex ? { ...r, valueTemplate: e.target.value } : r));
                        patch(index, { rows });
                      }}
                      placeholder="Value with {{mergeFields}}"
                      className={inputClass}
                    />
                    <button
                      onClick={() => patch(index, { rows: clause.rows.filter((_, i) => i !== rowIndex) })}
                      className="w-8 h-8 shrink-0 inline-flex items-center justify-center rounded-control text-muted-foreground hover:text-error hover:bg-error-bg transition-colors"
                      aria-label="Remove row"
                    >
                      <TrashIcon className="h-3.5 w-3.5" />
                    </button>
                  </div>
                ))}
                <button
                  onClick={() => patch(index, { rows: [...clause.rows, { label: '', valueTemplate: '' }] })}
                  className="inline-flex items-center gap-1.5 px-3 py-1.5 text-xs font-bold text-primary hover:bg-surface-navy rounded-control transition-colors"
                >
                  + Add row
                </button>
              </div>
            )}

            {clause.clauseType === 'CTA_BUTTON' && (
              <div className="grid grid-cols-1 sm:grid-cols-2 gap-3">
                <div>
                  <label className="block text-[0.6875rem] font-bold text-muted-foreground uppercase tracking-wider mb-1.5">Button label</label>
                  <input
                    type="text"
                    value={clause.bodyTemplate ?? ''}
                    onChange={(e) => patch(index, { bodyTemplate: e.target.value })}
                    className={inputClass}
                  />
                </div>
                <div>
                  <label className="block text-[0.6875rem] font-bold text-muted-foreground uppercase tracking-wider mb-1.5">Link</label>
                  <input
                    type="text"
                    value={clause.linkTemplate ?? ''}
                    onChange={(e) => patch(index, { linkTemplate: e.target.value })}
                    placeholder="{{someLink}}"
                    className={inputClass}
                  />
                </div>
              </div>
            )}
          </div>
        ))}

        <div className="flex flex-wrap gap-2">
          {(['SUBJECT', 'PARAGRAPH', 'DETAILS_BOX', 'CTA_BUTTON'] as EmailClauseType[]).map((type) => (
            <button
              key={type}
              onClick={() => addNewClause(type)}
              className="inline-flex items-center gap-1.5 px-4 py-2 text-xs font-bold uppercase tracking-wider text-muted-foreground border border-border rounded-full hover:border-primary hover:text-primary hover:bg-surface-navy transition-all"
            >
              + {EMAIL_CLAUSE_TYPE_LABELS[type]}
            </button>
          ))}
        </div>
      </div>

      {fieldsForKind.length > 0 && (
        <div className="enterprise-card p-5">
          <h4 className="text-sm font-bold text-foreground mb-1">Merge fields for this kind</h4>
          <p className="text-xs text-muted-foreground mb-3">Resolved per send. Type the token directly into any field above.</p>
          <div className="flex flex-wrap gap-1.5">
            {fieldsForKind.map((key) => (
              <code key={key} className="px-2.5 py-1 rounded-control border border-border bg-card font-mono text-xs font-semibold text-primary">
                {`{{${key}}}`}
              </code>
            ))}
          </div>
        </div>
      )}

      <div className="flex items-center justify-between enterprise-card px-6 py-4">
        <button
          onClick={() => onPreview(clauses)}
          className="inline-flex items-center gap-2 px-5 py-2.5 text-xs font-bold uppercase tracking-wider text-muted-foreground border-2 border-border rounded-full hover:border-primary hover:text-primary hover:bg-surface-navy transition-all"
        >
          <EyeIcon className="h-3.5 w-3.5" />
          Preview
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
    </div>
  );
};

export default EmailTemplateEditor;
