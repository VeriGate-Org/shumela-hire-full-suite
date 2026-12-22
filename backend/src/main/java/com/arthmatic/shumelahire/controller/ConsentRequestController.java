package com.arthmatic.shumelahire.controller;

import com.arthmatic.shumelahire.entity.ConsentRequest;
import com.arthmatic.shumelahire.entity.ConsentType;
import com.arthmatic.shumelahire.security.ActorResolver;
import com.arthmatic.shumelahire.service.ConsentRequestService;
import com.arthmatic.shumelahire.service.ESignatureService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/**
 * Candidate-facing consent forms (IDC recruitment, psychometric assessment, DOTS background
 * check) sent for e-signature, or flagged for manual/wet-signature handling. Register item #57.
 */
@RestController
@RequestMapping("/api")
public class ConsentRequestController {

    private static final Logger logger = LoggerFactory.getLogger(ConsentRequestController.class);

    @Autowired
    private ConsentRequestService consentRequestService;

    @Autowired
    private ESignatureService eSignatureService;

    @Autowired
    private ActorResolver actorResolver;

    @PostMapping("/applications/{applicationId}/consent-requests")
    @PreAuthorize("hasAnyRole('ADMIN', 'HR_MANAGER', 'RECRUITER', 'HR_ADMINISTRATOR')")
    public ResponseEntity<?> requestConsent(Authentication authentication,
                                             @PathVariable String applicationId,
                                             @RequestBody Map<String, String> request) {
        try {
            String requestedBy = actorResolver.userId(authentication).orElse(null);
            ConsentType consentType = ConsentType.valueOf(request.get("consentType"));
            ConsentRequest consent = consentRequestService.requestConsent(
                    applicationId, consentType, request.get("assessmentType"), requestedBy);
            return ResponseEntity.ok(consent);
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("error", "Invalid or missing consentType"));
        } catch (RuntimeException e) {
            logger.warn("Failed to request consent for application {}: {}", applicationId, e.getMessage());
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    @GetMapping("/applications/{applicationId}/consent-requests")
    @PreAuthorize("hasAnyRole('ADMIN', 'HR_MANAGER', 'RECRUITER', 'HIRING_MANAGER', 'HR_ADMINISTRATOR')")
    public ResponseEntity<List<ConsentRequest>> getConsents(@PathVariable String applicationId) {
        return ResponseEntity.ok(consentRequestService.getConsentsForApplication(applicationId));
    }

    @GetMapping("/consent-requests/pending-manual")
    @PreAuthorize("hasAnyRole('ADMIN', 'HR_MANAGER', 'RECRUITER', 'HR_ADMINISTRATOR')")
    public ResponseEntity<List<ConsentRequest>> getPendingManualCompletions() {
        return ResponseEntity.ok(consentRequestService.getPendingManualCompletions());
    }

    @PatchMapping("/consent-requests/{id}/manual-flag")
    @PreAuthorize("hasAnyRole('ADMIN', 'HR_MANAGER', 'RECRUITER', 'HR_ADMINISTRATOR')")
    public ResponseEntity<?> flagForManualHandling(Authentication authentication,
                                                     @PathVariable String id,
                                                     @RequestBody Map<String, String> request) {
        try {
            String actorId = actorResolver.userId(authentication).orElse(null);
            ConsentRequest consent = consentRequestService.flagForManualHandling(id, request.get("reason"), actorId);
            return ResponseEntity.ok(consent);
        } catch (RuntimeException e) {
            logger.warn("Failed to flag consent request {} for manual handling: {}", id, e.getMessage());
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    @PostMapping("/consent-requests/{id}/send")
    @PreAuthorize("hasAnyRole('ADMIN', 'HR_MANAGER', 'RECRUITER', 'HR_ADMINISTRATOR')")
    public ResponseEntity<?> sendForSignature(Authentication authentication,
                                               @PathVariable String id,
                                               @RequestBody Map<String, String> request) {
        String signerEmail = request.get("signerEmail");
        String signerName = request.get("signerName");
        if (signerEmail == null || signerName == null) {
            return ResponseEntity.badRequest().body(Map.of("error", "signerEmail and signerName are required"));
        }
        try {
            String actorId = actorResolver.userId(authentication).orElse(null);
            ConsentRequest consent = consentRequestService.sendForSignature(id, signerEmail, signerName, actorId);
            return ResponseEntity.ok(consent);
        } catch (RuntimeException e) {
            logger.warn("Failed to send consent request {} for signature: {}", id, e.getMessage());
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    @PatchMapping("/consent-requests/{id}/manual-completion")
    @PreAuthorize("hasAnyRole('ADMIN', 'HR_MANAGER', 'RECRUITER', 'HR_ADMINISTRATOR')")
    public ResponseEntity<?> recordManualCompletion(Authentication authentication,
                                                      @PathVariable String id,
                                                      @RequestBody Map<String, String> request) {
        try {
            String actorId = actorResolver.userId(authentication).orElse(null);
            ConsentRequest consent = consentRequestService.recordManualCompletion(id, actorId, request.get("note"));
            return ResponseEntity.ok(consent);
        } catch (RuntimeException e) {
            logger.warn("Failed to record manual completion for consent request {}: {}", id, e.getMessage());
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    @GetMapping("/consent-requests/{id}/status")
    @PreAuthorize("hasAnyRole('ADMIN', 'HR_MANAGER', 'RECRUITER', 'HIRING_MANAGER', 'HR_ADMINISTRATOR')")
    public ResponseEntity<?> getStatus(@PathVariable String id) {
        return consentRequestService.findById(id)
                .map(consent -> {
                    if (consent.getESignatureEnvelopeId() != null) {
                        String liveStatus = eSignatureService.getEnvelopeStatus(consent.getESignatureEnvelopeId());
                        return ResponseEntity.ok(Map.of(
                                "id", consent.getId(),
                                "envelopeId", consent.getESignatureEnvelopeId(),
                                "status", liveStatus));
                    }
                    return ResponseEntity.ok(Map.of(
                            "id", consent.getId(),
                            "status", consent.getStatus().name()));
                })
                .orElseGet(() -> ResponseEntity.status(HttpStatus.NOT_FOUND).build());
    }

    @GetMapping("/consent-requests/{id}/signed-document")
    @PreAuthorize("hasAnyRole('ADMIN', 'HR_MANAGER', 'RECRUITER', 'HR_ADMINISTRATOR')")
    public ResponseEntity<byte[]> getSignedDocument(@PathVariable String id) {
        ConsentRequest consent = consentRequestService.findById(id)
                .orElseThrow(() -> new RuntimeException("Consent request not found: " + id));

        if (consent.getESignatureEnvelopeId() == null) {
            return ResponseEntity.notFound().build();
        }

        byte[] signedDoc = eSignatureService.getSignedDocument(consent.getESignatureEnvelopeId());

        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_PDF);
        headers.setContentDisposition(ContentDisposition.attachment()
                .filename("signed-consent-" + id + ".pdf").build());

        return new ResponseEntity<>(signedDoc, headers, HttpStatus.OK);
    }
}
