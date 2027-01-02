import { apiFetch, refusalMessage } from '@/lib/api-fetch';
import {
  EmailTemplate,
  EmailTemplateKind,
  EmailTemplatePreviewRequest,
  EmailTemplatePreviewResponse,
} from '@/types/emailTemplate';

export const emailTemplateService = {
  /** Always creates a new revision — there is no update endpoint. Version numbering and forcing
   *  isActive=false both happen server-side. */
  async createTemplate(kind: EmailTemplateKind, clauses: EmailTemplate['clauses']): Promise<EmailTemplate> {
    const response = await apiFetch('/api/email-templates', {
      method: 'POST',
      body: JSON.stringify({ kind, clauses }),
    });
    if (!response.ok) throw new Error(await refusalMessage(response));
    return response.json();
  },

  /** Every revision ever saved for this kind, newest first — doubles as version history. */
  async listTemplates(kind: EmailTemplateKind): Promise<EmailTemplate[]> {
    const response = await apiFetch(`/api/email-templates?kind=${kind}`);
    if (!response.ok) throw new Error(await refusalMessage(response));
    return response.json();
  },

  async getTemplate(id: string): Promise<EmailTemplate | null> {
    const response = await apiFetch(`/api/email-templates/${id}`);
    if (response.status === 404) return null;
    if (!response.ok) throw new Error(await refusalMessage(response));
    return response.json();
  },

  /** Activates this revision and deactivates the prior active one for the same kind. Rejects
   *  (400) with a human-readable reason if the clauses' subject coverage is ambiguous. */
  async activateTemplate(id: string): Promise<EmailTemplate> {
    const response = await apiFetch(`/api/email-templates/${id}/activate`, { method: 'POST' });
    if (!response.ok) throw new Error(await refusalMessage(response));
    return response.json();
  },

  /** Renders a possibly-unsaved clause list directly — the editor's Preview button works on a
   *  draft nobody has saved yet. */
  async previewTemplate(request: EmailTemplatePreviewRequest): Promise<EmailTemplatePreviewResponse> {
    const response = await apiFetch('/api/email-templates/preview', {
      method: 'POST',
      body: JSON.stringify(request),
    });
    if (!response.ok) throw new Error(await refusalMessage(response));
    return response.json();
  },
};
