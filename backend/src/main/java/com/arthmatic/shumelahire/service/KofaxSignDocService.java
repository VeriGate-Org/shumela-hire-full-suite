package com.arthmatic.shumelahire.service;

import com.arthmatic.shumelahire.entity.Offer;
import com.arthmatic.shumelahire.entity.OfferStatus;
import com.arthmatic.shumelahire.repository.OfferDataRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.*;
import org.springframework.stereotype.Service;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestTemplate;

import java.time.Instant;
import java.time.LocalDateTime;
import java.util.*;

/**
 * Kofax SignDoc REST v8 provider, active only when {@code esignature.provider=kofax}.
 * <p>
 * SignDoc models a signature request as a "package" rather than an envelope:
 * {@code POST /rest/v8/package} creates it (document + signer + signature field
 * widget), {@code POST /packages/{id}/scheduler} sends it, and its lifecycle is
 * read back as a package {@code state} (DRAFT / PREPARED / STARTED / COMPLETE /
 * REJECTED / EXPIRED / CANCELED) rather than DocuSign's envelope status. Those
 * states are normalised to the same sent/completed/declined/voided/expired
 * vocabulary {@link LocalESignatureService} and {@link DocuSignService} use, so
 * the frontend doesn't need to know which provider is wired in.
 */
@Service
@ConditionalOnProperty(name = "esignature.provider", havingValue = "kofax")
public class KofaxSignDocService implements ESignatureService {

    private static final Logger logger = LoggerFactory.getLogger(KofaxSignDocService.class);

    @Value("${kofax.base-url}")
    private String baseUrl;

    @Value("${kofax.username}")
    private String username;

    @Value("${kofax.password}")
    private String password;

    @Value("${kofax.webhook-auth-token:}")
    private String webhookAuthToken;

    @Autowired
    private OfferDataRepository offerRepository;

    @Autowired
    private ESignatureEventApplier eventApplier;

    private final RestTemplate restTemplate = new RestTemplate();

    private String cachedAccessToken;
    private Instant tokenExpiresAt;

    @Override
    public String sendForSignature(Offer offer, String signerEmail, String signerName) {
        logger.info("Sending offer {} for e-signature to {} via Kofax SignDoc", offer.getOfferNumber(), signerEmail);

        String documentContent = buildOfferDocument(offer);
        String packageId = createPackage(
            "Offer Letter - " + offer.getOfferNumber(),
            documentContent.getBytes(),
            "text/html",
            signerEmail, signerName
        );
        startPackage(packageId);

        offer.setESignatureEnvelopeId(packageId);
        offer.setESignatureStatus("sent");
        offer.setESignatureSentAt(LocalDateTime.now());
        offer.setESignatureProvider("kofax");
        offer.setESignatureSignerEmail(signerEmail);
        offer.setStatus(OfferStatus.AWAITING_SIGNATURE);
        offerRepository.save(offer);

        logger.info("SignDoc package created: {} for offer {}", packageId, offer.getOfferNumber());
        return packageId;
    }

    @Override
    public String sendDocumentForSignature(String title, byte[] documentBytes, String contentType,
                                            String signerEmail, String signerName,
                                            String callbackEntityType, String callbackEntityId) {
        logger.info("Sending document '{}' for e-signature to {} via Kofax SignDoc (entity: {}:{})",
            title, signerEmail, callbackEntityType, callbackEntityId);

        String packageId = createPackage(title, documentBytes, contentType, signerEmail, signerName);
        startPackage(packageId);

        logger.info("SignDoc package created: {} for document '{}'", packageId, title);
        return packageId;
    }

    @Override
    public String getEnvelopeStatus(String packageId) {
        HttpHeaders headers = createAuthHeaders();
        HttpEntity<Void> request = new HttpEntity<>(headers);

        try {
            ResponseEntity<Map> response = restTemplate.exchange(
                baseUrl + "/rest/v8/packages/" + packageId,
                HttpMethod.GET,
                request,
                Map.class
            );
            String state = (String) response.getBody().get("state");
            return normaliseState(state);
        } catch (Exception e) {
            logger.error("Failed to get package status for {}: {}", packageId, e.getMessage());
            throw new RuntimeException("Failed to get envelope status", e);
        }
    }

    @Override
    public byte[] getSignedDocument(String packageId) {
        HttpHeaders headers = createAuthHeaders();

        try {
            restTemplate.exchange(
                baseUrl + "/rest/v8/packages/" + packageId + "/createFinalDocument",
                HttpMethod.POST,
                new HttpEntity<>(headers),
                Void.class
            );

            HttpHeaders downloadHeaders = createAuthHeaders();
            downloadHeaders.setAccept(List.of(MediaType.APPLICATION_PDF));
            ResponseEntity<byte[]> response = restTemplate.exchange(
                baseUrl + "/rest/v8/packages/" + packageId + "/finaldocument",
                HttpMethod.GET,
                new HttpEntity<>(downloadHeaders),
                byte[].class
            );
            return response.getBody();
        } catch (Exception e) {
            logger.error("Failed to get signed document for {}: {}", packageId, e.getMessage());
            throw new RuntimeException("Failed to retrieve signed document", e);
        }
    }

    @Override
    @SuppressWarnings("unchecked")
    public void handleWebhookEvent(Map<String, Object> event) {
        String eventType = (String) event.get("event");
        String packageId = (String) event.get("packageId");
        if (packageId == null) return;

        String state = (String) event.get("state");
        String appliedEvent = switch (normaliseState(state)) {
            case "completed" -> ESignatureEventApplier.EVENT_COMPLETED;
            case "declined" -> ESignatureEventApplier.EVENT_DECLINED;
            case "voided", "expired" -> ESignatureEventApplier.EVENT_VOIDED;
            default -> null;
        };

        if (appliedEvent == null) {
            logger.info("Kofax SignDoc webhook: event={}, packageId={}, state={} (no state transition)",
                eventType, packageId, state);
            return;
        }

        logger.info("Kofax SignDoc webhook: event={}, packageId={}, state={}", eventType, packageId, state);
        eventApplier.apply(packageId, appliedEvent);
    }

    /**
     * SignDoc webhooks carry a shared secret in {@code x-auth-token}, configured
     * on the SignDoc side when the webhook is registered. Unlike DocuSign's
     * unused {@code webhookHmacKey}, this is actually checked — an unconfigured
     * secret fails closed rather than silently trusting every caller.
     */
    @Override
    public boolean verifyWebhookSignature(Map<String, String> headers, Map<String, Object> event) {
        if (webhookAuthToken == null || webhookAuthToken.isBlank()) {
            logger.warn("Kofax webhook received but kofax.webhook-auth-token is not configured; rejecting");
            return false;
        }
        String presented = headers == null ? null : headers.get("x-auth-token");
        return webhookAuthToken.equals(presented);
    }

    @Override
    public void voidEnvelope(String packageId, String reason) {
        HttpHeaders headers = createAuthHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);

        try {
            restTemplate.exchange(
                baseUrl + "/rest/v8/packages/" + packageId,
                HttpMethod.DELETE,
                new HttpEntity<>(headers),
                Void.class
            );
            logger.info("SignDoc package {} voided: {}", packageId, reason);
        } catch (Exception e) {
            logger.error("Failed to void package {}: {}", packageId, e.getMessage());
            throw new RuntimeException("Failed to void envelope", e);
        }
    }

    private String createPackage(String title, byte[] documentBytes, String contentType,
                                   String signerEmail, String signerName) {
        Map<String, Object> document = new HashMap<>();
        document.put("name", title);
        document.put("mimeType", contentType != null ? contentType : "application/pdf");
        document.put("content", Base64.getEncoder().encodeToString(documentBytes));

        // Fixed bottom-of-page-one placement, pending the field layout IDC's SignDoc
        // configuration actually expects (Janine holds that detail) — see the Kofax
        // SignDoc Integration research brief, 9 Dec 2026.
        Map<String, Object> signatureField = new HashMap<>();
        signatureField.put("documentIndex", 0);
        signatureField.put("page", 1);
        signatureField.put("x", 100);
        signatureField.put("y", 700);
        signatureField.put("width", 200);
        signatureField.put("height", 50);
        signatureField.put("fieldType", "SIGNATURE");

        Map<String, Object> signer = new HashMap<>();
        signer.put("email", signerEmail);
        signer.put("name", signerName);
        signer.put("order", 1);
        signer.put("fields", List.of(signatureField));

        Map<String, Object> body = new HashMap<>();
        body.put("name", title);
        body.put("documents", List.of(document));
        body.put("signers", List.of(signer));
        body.put("workflowType", "SEQUENTIAL");

        HttpHeaders headers = createAuthHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);

        try {
            ResponseEntity<Map> response = restTemplate.exchange(
                baseUrl + "/rest/v8/package",
                HttpMethod.POST,
                new HttpEntity<>(body, headers),
                Map.class
            );
            return (String) response.getBody().get("id");
        } catch (Exception e) {
            logger.error("Failed to create SignDoc package '{}': {}", title, e.getMessage());
            throw new RuntimeException("Failed to send document for signature", e);
        }
    }

    private void startPackage(String packageId) {
        HttpHeaders headers = createAuthHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);

        try {
            restTemplate.exchange(
                baseUrl + "/rest/v8/packages/" + packageId + "/scheduler",
                HttpMethod.POST,
                new HttpEntity<>(Map.of(), headers),
                Void.class
            );
        } catch (Exception e) {
            logger.error("Failed to start SignDoc package {}: {}", packageId, e.getMessage());
            throw new RuntimeException("Failed to send document for signature", e);
        }
    }

    private String normaliseState(String state) {
        if (state == null) return "not_sent";
        return switch (state.toUpperCase(Locale.ROOT)) {
            case "DRAFT", "PREPARED", "STARTED" -> "sent";
            case "COMPLETE", "COMPLETED" -> "completed";
            case "REJECTED" -> "declined";
            case "EXPIRED" -> "expired";
            case "CANCELED", "CANCELLED" -> "voided";
            default -> state.toLowerCase(Locale.ROOT);
        };
    }

    private String buildOfferDocument(Offer offer) {
        return "<html><body>" +
            "<h1>Offer of Employment</h1>" +
            "<p>Offer Number: " + offer.getOfferNumber() + "</p>" +
            "<p>Position: " + offer.getJobTitle() + "</p>" +
            "<p>Department: " + offer.getDepartment() + "</p>" +
            "<p>Base Salary: " + offer.getCurrency() + " " + offer.getBaseSalary() + "</p>" +
            "<p>Start Date: " + offer.getStartDate() + "</p>" +
            "<br/><p>Signature: _______________</p>" +
            "<p>Date: _______________</p>" +
            "</body></html>";
    }

    private HttpHeaders createAuthHeaders() {
        HttpHeaders headers = new HttpHeaders();
        headers.set("Authorization", "Bearer " + getAccessToken());
        return headers;
    }

    private synchronized String getAccessToken() {
        if (cachedAccessToken != null && tokenExpiresAt != null && Instant.now().isBefore(tokenExpiresAt)) {
            return cachedAccessToken;
        }

        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_FORM_URLENCODED);

        MultiValueMap<String, String> body = new LinkedMultiValueMap<>();
        body.add("username", username);
        body.add("password", password);

        try {
            ResponseEntity<Map> response = restTemplate.exchange(
                baseUrl + "/rest/v8/users/authentication",
                HttpMethod.POST,
                new HttpEntity<>(body, headers),
                Map.class
            );

            Map<String, Object> tokenResponse = response.getBody();
            cachedAccessToken = (String) tokenResponse.get("token");
            // SignDoc bearer tokens are valid for 4 hours; refresh a little early.
            tokenExpiresAt = Instant.now().plusSeconds(4 * 3600 - 100);

            logger.info("Kofax SignDoc access token obtained");
            return cachedAccessToken;
        } catch (Exception e) {
            logger.error("Failed to obtain Kofax SignDoc access token: {}", e.getMessage());
            throw new RuntimeException("Failed to obtain Kofax SignDoc access token", e);
        }
    }
}
