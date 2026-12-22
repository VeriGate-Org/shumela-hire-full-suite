import { apiFetch } from '@/lib/api-fetch';

export const contractDocumentService = {
  /** The actual merged offer document — letter plus full agreement — as it will be sent for
   *  signature. Mirrors how eSignatureService's getSignedDocument fetches a PDF blob, but for
   *  review before sending rather than after signing. */
  async previewOfferDocument(offerId: number): Promise<Blob> {
    const response = await apiFetch(`/api/offers/${offerId}/document/preview`);
    if (!response.ok) {
      let message = 'Failed to generate offer document preview';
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
};
