'use client';

import React, { useCallback, useEffect, useState } from 'react';
import {
  EMAIL_TEMPLATE_CONDITION_KEYS,
  EmailClause,
  EmailTemplateKind,
  EmailTemplatePreviewResponse,
} from '@/types/emailTemplate';
import { buildSampleFields } from '@/app/(app)/admin/email-templates/library';
import { emailTemplateService } from '@/services/emailTemplateService';
import { sanitizeHtmlForRender } from '@/lib/richText';
import { ArrowLeftIcon, ArrowPathIcon } from '@heroicons/react/24/outline';

interface EmailTemplatePreviewProps {
  kind: EmailTemplateKind;
  clauses: EmailClause[];
  onBack: () => void;
}

const EmailTemplatePreview: React.FC<EmailTemplatePreviewProps> = ({ kind, clauses, onBack }) => {
  const [conditionContext, setConditionContext] = useState<string>('');
  const [result, setResult] = useState<EmailTemplatePreviewResponse | null>(null);
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const conditionOptions = EMAIL_TEMPLATE_CONDITION_KEYS[kind];
  const fields = buildSampleFields(kind);

  const render = useCallback(async () => {
    setLoading(true);
    setError(null);
    try {
      const response = await emailTemplateService.previewTemplate({
        kind,
        clauses,
        fields,
        conditionContext: conditionContext || null,
      });
      setResult(response);
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Failed to render preview');
    } finally {
      setLoading(false);
    }
    // fields is derived fresh from kind each render and is not itself a trigger.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [kind, clauses, conditionContext]);

  useEffect(() => {
    void render();
  }, [render]);

  return (
    <div className="space-y-6">
      <div className="enterprise-card px-6 py-4">
        <div className="flex items-center gap-3">
          <button
            onClick={onBack}
            className="w-9 h-9 inline-flex items-center justify-center rounded-control border border-border bg-card text-muted-foreground hover:border-primary hover:text-primary hover:bg-surface-navy transition-all"
            title="Back to editor"
            aria-label="Back to editor"
          >
            <ArrowLeftIcon className="h-4 w-4" />
          </button>
          <div>
            <h3 className="text-[1.0625rem] font-bold text-foreground">Preview</h3>
            <p className="text-xs text-muted-foreground">
              Rendered from the current draft against sample data, not a real record
            </p>
          </div>
        </div>
      </div>

      <div className="flex flex-wrap items-center gap-3">
        {conditionOptions && (
          <select
            value={conditionContext}
            onChange={(e) => setConditionContext(e.target.value)}
            aria-label="Preview condition context"
            className="px-3 py-2 text-sm border border-border rounded-control bg-background text-foreground focus:outline-none focus:ring-2 focus:ring-primary/20 focus:border-primary transition-colors"
          >
            <option value="">Default (no condition matched)</option>
            {conditionOptions.map((o) => (
              <option key={o.key} value={o.key}>{o.label}</option>
            ))}
          </select>
        )}
        <button
          onClick={render}
          disabled={loading}
          className="inline-flex items-center gap-2 px-4 py-2 text-xs font-bold uppercase tracking-wider text-muted-foreground border border-border rounded-full hover:border-primary hover:text-primary hover:bg-surface-navy transition-all disabled:opacity-50"
        >
          <ArrowPathIcon className={`h-3.5 w-3.5 ${loading ? 'animate-spin' : ''}`} />
          Re-render
        </button>
      </div>

      {error && (
        <div className="bg-error-bg border border-error/30 rounded-card p-4 text-sm text-error-on-tint">{error}</div>
      )}

      {result && (
        <div className="grid grid-cols-1 lg:grid-cols-[1fr_320px] gap-6">
          <div className="enterprise-card p-6 bg-card">
            <div className="mb-4 pb-3 border-b border-border">
              <span className="text-[0.6875rem] text-muted-foreground uppercase tracking-wider font-bold">Subject: </span>
              <span className="text-sm font-semibold text-foreground">{result.subject}</span>
            </div>
            <div
              className="prose prose-sm dark:prose-invert max-w-none text-sm leading-relaxed"
              dangerouslySetInnerHTML={{ __html: sanitizeHtmlForRender(result.html) }}
            />
          </div>

          <div className="enterprise-card p-5 h-fit">
            <h4 className="text-sm font-bold text-foreground mb-3">Clauses evaluated for this record</h4>
            <div className="space-y-2.5">
              {result.matches.map((match, i) => (
                <div key={i} className="flex items-start gap-2 text-xs">
                  <span className={`mt-0.5 ${match.matched ? 'text-success' : 'text-muted-foreground'}`}>●</span>
                  <div>
                    <div className={`font-semibold ${match.matched ? 'text-foreground' : 'text-muted-foreground'}`}>{match.label}</div>
                    <div className="text-muted-foreground">{match.reason}</div>
                  </div>
                </div>
              ))}
            </div>
          </div>
        </div>
      )}
    </div>
  );
};

export default EmailTemplatePreview;
