package com.arthmatic.shumelahire.service;

import com.arthmatic.shumelahire.entity.Offer;
import java.util.Map;

public interface ESignatureService {
    String sendForSignature(Offer offer, String signerEmail, String signerName);
    String sendDocumentForSignature(String title, byte[] documentBytes, String contentType,
                                     String signerEmail, String signerName,
                                     String callbackEntityType, String callbackEntityId);
    String getEnvelopeStatus(String envelopeId);
    byte[] getSignedDocument(String envelopeId);
    void handleWebhookEvent(Map<String, Object> event);
    void voidEnvelope(String envelopeId, String reason);

    /**
     * Verify an inbound webhook actually came from the provider before
     * {@link #handleWebhookEvent} is trusted to act on it. Defaults to
     * permissive so providers that don't support verification (today:
     * {@code local}, and {@code docusign} pending its own HMAC check) are
     * unaffected; a provider that can verify should override this and fail
     * closed rather than silently accept unauthenticated callbacks.
     */
    default boolean verifyWebhookSignature(Map<String, String> headers, Map<String, Object> event) {
        return true;
    }
}
