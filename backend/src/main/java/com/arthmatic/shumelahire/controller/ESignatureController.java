package com.arthmatic.shumelahire.controller;

import com.arthmatic.shumelahire.entity.EmployeeDocument;
import com.arthmatic.shumelahire.entity.Offer;
import com.arthmatic.shumelahire.repository.EmployeeDocumentDataRepository;
import com.arthmatic.shumelahire.repository.OfferDataRepository;
import com.arthmatic.shumelahire.service.ESignatureService;
import com.arthmatic.shumelahire.service.FileStorageService;
import com.arthmatic.shumelahire.service.LocalESignatureService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/esignature")
public class ESignatureController {

    /** Approved, and not yet answered by the candidate. */
    private static final java.util.Set<com.arthmatic.shumelahire.entity.OfferStatus> SIGNABLE = java.util.EnumSet.of(
            com.arthmatic.shumelahire.entity.OfferStatus.APPROVED,
            com.arthmatic.shumelahire.entity.OfferStatus.SENT,
            com.arthmatic.shumelahire.entity.OfferStatus.AWAITING_SIGNATURE);

    @Autowired
    private ESignatureService eSignatureService;

    @Autowired
    private OfferDataRepository offerRepository;

    @Autowired
    private EmployeeDocumentDataRepository employeeDocumentRepository;

    @Autowired
    private FileStorageService fileStorageService;

    @Value("${esignature.provider:local}")
    private String provider;

    /**
     * Which provider is wired in, so the UI can label signatures honestly and
     * offer the simulate action only where it exists.
     */
    @GetMapping("/provider")
    public ResponseEntity<?> getProvider() {
        return ResponseEntity.ok(Map.of(
            "provider", provider,
            "simulated", LocalESignatureService.PROVIDER.equals(provider)
        ));
    }

    @PostMapping("/offers/{offerId}/send")
    @PreAuthorize("hasAnyRole('ADMIN', 'HR_MANAGER', 'RECRUITER', 'HR_ADMINISTRATOR')")
    public ResponseEntity<?> sendForSignature(
            @PathVariable String offerId,
            @RequestBody Map<String, String> request) {
        Offer offer = offerRepository.findById(offerId)
            .orElseThrow(() -> new RuntimeException("Offer not found: " + offerId));

        String signerEmail = request.get("signerEmail");
        String signerName = request.get("signerName");

        if (signerEmail == null || signerName == null) {
            return ResponseEntity.badRequest().body(Map.of("error", "signerEmail and signerName are required"));
        }

        // Nothing below checks this, so without it an offer could reach the candidate unapproved.
        if (!SIGNABLE.contains(offer.getStatus())) {
            return ResponseEntity.badRequest().body(Map.of("error",
                    "Only an approved offer can be sent for signature. This one is "
                            + offer.getStatus().getDisplayName().toLowerCase() + "."));
        }

        String envelopeId = eSignatureService.sendForSignature(offer, signerEmail, signerName);
        return ResponseEntity.ok(Map.of(
            "envelopeId", envelopeId,
            "status", "sent",
            "offerId", offerId
        ));
    }

    @GetMapping("/offers/{offerId}/status")
    @PreAuthorize("hasAnyRole('ADMIN', 'HR_MANAGER', 'RECRUITER', 'HR_ADMINISTRATOR')")
    public ResponseEntity<?> getSignatureStatus(@PathVariable String offerId) {
        Offer offer = offerRepository.findById(offerId)
            .orElseThrow(() -> new RuntimeException("Offer not found: " + offerId));

        if (offer.getESignatureEnvelopeId() == null) {
            return ResponseEntity.ok(Map.of("status", "not_sent", "offerId", offerId));
        }

        String status = eSignatureService.getEnvelopeStatus(offer.getESignatureEnvelopeId());
        return ResponseEntity.ok(Map.of(
            "envelopeId", offer.getESignatureEnvelopeId(),
            "status", status,
            "offerId", offerId
        ));
    }

    @GetMapping("/offers/{offerId}/document")
    @PreAuthorize("hasAnyRole('ADMIN', 'HR_MANAGER', 'RECRUITER', 'HR_ADMINISTRATOR')")
    public ResponseEntity<byte[]> getSignedDocument(@PathVariable String offerId) {
        Offer offer = offerRepository.findById(offerId)
            .orElseThrow(() -> new RuntimeException("Offer not found: " + offerId));

        if (offer.getESignatureEnvelopeId() == null) {
            return ResponseEntity.notFound().build();
        }

        byte[] document = eSignatureService.getSignedDocument(offer.getESignatureEnvelopeId());

        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_PDF);
        headers.setContentDispositionFormData("attachment", "signed-offer-" + offer.getOfferNumber() + ".pdf");

        return new ResponseEntity<>(document, headers, HttpStatus.OK);
    }

    // ==================== Employee Document E-Signature ====================

    @PostMapping("/documents/{documentId}/send")
    @PreAuthorize("hasAnyRole('ADMIN', 'HR_MANAGER', 'EMPLOYEE')")
    public ResponseEntity<?> sendDocumentForSignature(
            @PathVariable String documentId,
            @RequestBody Map<String, String> request) {
        EmployeeDocument document = employeeDocumentRepository.findById(documentId)
            .orElseThrow(() -> new RuntimeException("Document not found: " + documentId));

        String signerEmail = request.get("signerEmail");
        String signerName = request.get("signerName");

        if (signerEmail == null || signerName == null) {
            return ResponseEntity.badRequest().body(Map.of("error", "signerEmail and signerName are required"));
        }

        try {
            byte[] fileBytes = fileStorageService.download(document.getFileUrl());

            String envelopeId = eSignatureService.sendDocumentForSignature(
                document.getTitle(),
                fileBytes,
                document.getContentType(),
                signerEmail, signerName,
                "EMPLOYEE_DOCUMENT", documentId
            );

            document.setESignatureEnvelopeId(envelopeId);
            document.setESignatureStatus("sent");
            document.setESignatureSentAt(java.time.LocalDateTime.now());
            document.setESignatureSignerEmail(signerEmail);
            employeeDocumentRepository.save(document);

            return ResponseEntity.ok(Map.of(
                "envelopeId", envelopeId,
                "status", "sent",
                "documentId", documentId
            ));
        } catch (java.io.IOException e) {
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                    .body(Map.of("error", "Failed to read document file"));
        }
    }

    @GetMapping("/documents/{documentId}/status")
    @PreAuthorize("hasAnyRole('ADMIN', 'HR_MANAGER', 'EMPLOYEE')")
    public ResponseEntity<?> getDocumentSignatureStatus(@PathVariable String documentId) {
        EmployeeDocument document = employeeDocumentRepository.findById(documentId)
            .orElseThrow(() -> new RuntimeException("Document not found: " + documentId));

        if (document.getESignatureEnvelopeId() == null) {
            return ResponseEntity.ok(Map.of("status", "not_sent", "documentId", documentId));
        }

        String status = eSignatureService.getEnvelopeStatus(document.getESignatureEnvelopeId());
        return ResponseEntity.ok(Map.of(
            "envelopeId", document.getESignatureEnvelopeId(),
            "status", status,
            "documentId", documentId
        ));
    }

    @GetMapping("/documents/{documentId}/signed-document")
    @PreAuthorize("hasAnyRole('ADMIN', 'HR_MANAGER', 'EMPLOYEE')")
    public ResponseEntity<?> getSignedEmployeeDocument(@PathVariable String documentId) {
        EmployeeDocument document = employeeDocumentRepository.findById(documentId)
            .orElseThrow(() -> new RuntimeException("Document not found: " + documentId));

        if (document.getESignatureEnvelopeId() == null) {
            return ResponseEntity.notFound().build();
        }

        byte[] signedDoc = eSignatureService.getSignedDocument(document.getESignatureEnvelopeId());

        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_PDF);
        headers.setContentDispositionFormData("attachment",
                "signed-" + (document.getFilename() != null ? document.getFilename() : documentId + ".pdf"));

        return new ResponseEntity<>(signedDoc, headers, HttpStatus.OK);
    }

    // ==================== Webhook ====================

    @PostMapping("/webhook")
    public ResponseEntity<Void> handleWebhook(
            @RequestBody Map<String, Object> event,
            @RequestHeader HttpHeaders requestHeaders) {
        // HttpHeaders is case-insensitive on lookup; a plain Map<String,String> is not,
        // and provider webhook senders don't agree on the case of their auth header.
        Map<String, String> headers = new java.util.HashMap<>();
        requestHeaders.forEach((name, values) -> {
            if (!values.isEmpty()) headers.put(name.toLowerCase(), values.get(0));
        });

        if (!eSignatureService.verifyWebhookSignature(headers, event)) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        }
        eSignatureService.handleWebhookEvent(event);
        return ResponseEntity.ok().build();
    }

    @PostMapping("/offers/{offerId}/void")
    @PreAuthorize("hasAnyRole('ADMIN', 'HR_MANAGER')")
    public ResponseEntity<?> voidEnvelope(
            @PathVariable String offerId,
            @RequestBody Map<String, String> request) {
        Offer offer = offerRepository.findById(offerId)
            .orElseThrow(() -> new RuntimeException("Offer not found: " + offerId));

        if (offer.getESignatureEnvelopeId() == null) {
            return ResponseEntity.badRequest().body(Map.of("error", "No envelope found for this offer"));
        }

        String reason = request.getOrDefault("reason", "Offer voided");
        eSignatureService.voidEnvelope(offer.getESignatureEnvelopeId(), reason);

        return ResponseEntity.ok(Map.of(
            "message", "Envelope voided",
            "offerId", offerId
        ));
    }
}
