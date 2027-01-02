import { apiFetch, refusalMessage } from '@/lib/api-fetch';
import {
  ContractDocumentKind,
  ContractTemplate,
  ContractTemplatePreviewRequest,
  OfferSummary,
} from '@/types/contractTemplate';

export const contractTemplateService = {
  /** Always creates a new revision — there is no update endpoint. Version numbering and forcing
   *  isActive=false both happen server-side, same as email templates. */
  async createTemplate(documentKind: ContractDocumentKind, clauses: ContractTemplate['clauses']): Promise<ContractTemplate> {
    const response = await apiFetch('/api/contract-templates', {
      method: 'POST',
      body: JSON.stringify({ documentKind, clauses }),
    });
    if (!response.ok) throw new Error(await refusalMessage(response));
    return response.json();
  },

  /** Every revision ever saved for this kind, newest first — doubles as version history. */
  async listTemplates(documentKind: ContractDocumentKind): Promise<ContractTemplate[]> {
    const response = await apiFetch(`/api/contract-templates?documentKind=${documentKind}`);
    if (!response.ok) throw new Error(await refusalMessage(response));
    return response.json();
  },

  async getTemplate(id: string): Promise<ContractTemplate | null> {
    const response = await apiFetch(`/api/contract-templates/${id}`);
    if (response.status === 404) return null;
    if (!response.ok) throw new Error(await refusalMessage(response));
    return response.json();
  },

  /** Activates this revision and deactivates the prior active one for the same document kind. */
  async activateTemplate(id: string): Promise<ContractTemplate> {
    const response = await apiFetch(`/api/contract-templates/${id}/activate`, { method: 'POST' });
    if (!response.ok) throw new Error(await refusalMessage(response));
    return response.json();
  },

  /** Renders a real offer's PDF with this (possibly unsaved) draft's clauses substituted for the
   *  given document kind — mirrors contractDocumentService.previewOfferDocument's blob-handling
   *  shape, since this returns application/pdf bytes, not JSON. */
  async previewDraft(request: ContractTemplatePreviewRequest): Promise<Blob> {
    const response = await apiFetch('/api/contract-templates/preview', {
      method: 'POST',
      body: JSON.stringify(request),
    });
    if (!response.ok) {
      let message = 'Failed to render preview';
      try {
        const body = await response.json();
        if (body?.error) message = body.error;
      } catch {
        // keep the generic message
      }
      throw new Error(message);
    }
    return response.blob();
  },

  /** A short list of real offers to preview a draft against — reuses the same
   *  `/api/offers/search` endpoint `OfferManagement.tsx` already calls, rather than a new
   *  endpoint just for this picker. */
  async searchOffers(query: string): Promise<OfferSummary[]> {
    const params = new URLSearchParams({ page: '0', size: '10' });
    if (query.trim()) params.set('jobTitle', query.trim());
    const response = await apiFetch(`/api/offers/search?${params}`);
    if (!response.ok) return [];
    const data = await response.json();
    const content = Array.isArray(data?.content) ? data.content : [];
    return content.map((offer: Record<string, unknown>): OfferSummary => ({
      id: String(offer.id),
      offerNumber: String(offer.offerNumber ?? ''),
      jobTitle: String(offer.jobTitle ?? ''),
      offerType: String(offer.offerType ?? ''),
      candidateName: (offer.application as Record<string, unknown> | undefined)?.applicant
        ? String((((offer.application as Record<string, unknown>).applicant as Record<string, unknown>).fullName ?? ''))
        : undefined,
    }));
  },
};
