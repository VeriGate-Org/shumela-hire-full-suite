package com.arthmatic.shumelahire.controller;

import com.arthmatic.shumelahire.entity.PsychometricAssessmentConsent;
import com.arthmatic.shumelahire.security.ActorResolver;
import com.arthmatic.shumelahire.service.PsychometricAssessmentConsentService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/**
 * Consent capture for a psychometric assessment. Scaffold only — no SHL/partner API call happens
 * anywhere behind this; see {@link PsychometricAssessmentConsentService}.
 *
 * @deprecated Superseded by {@link ConsentRequestController}'s {@code /api/applications/{id}/consent-requests}
 * endpoints (register item #57), which actually send the form for e-signature. Retained so
 * existing tests don't break; do not add new callers.
 */
@Deprecated
@RestController
@RequestMapping("/api")
public class PsychometricAssessmentConsentController {

    private static final Logger logger = LoggerFactory.getLogger(PsychometricAssessmentConsentController.class);

    @Autowired
    private PsychometricAssessmentConsentService consentService;

    @Autowired
    private ActorResolver actorResolver;

    @PostMapping("/applications/{applicationId}/psychometric-consent")
    @PreAuthorize("hasAnyRole('ADMIN', 'HR_MANAGER', 'RECRUITER')")
    public ResponseEntity<?> requestConsent(Authentication authentication,
                                            @PathVariable String applicationId,
                                            @RequestBody Map<String, String> request) {
        try {
            String requestedBy = actorResolver.userId(authentication).orElse(null);
            PsychometricAssessmentConsent consent = consentService.requestConsent(
                    applicationId, request.get("assessmentType"), requestedBy);
            return ResponseEntity.ok(consent);
        } catch (RuntimeException e) {
            logger.warn("Failed to request psychometric consent for application {}: {}", applicationId, e.getMessage());
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    @GetMapping("/applications/{applicationId}/psychometric-consent")
    @PreAuthorize("hasAnyRole('ADMIN', 'HR_MANAGER', 'RECRUITER', 'HIRING_MANAGER')")
    public ResponseEntity<List<PsychometricAssessmentConsent>> getConsents(@PathVariable String applicationId) {
        return ResponseEntity.ok(consentService.getConsentsForApplication(applicationId));
    }

    @PatchMapping("/psychometric-consent/{id}")
    @PreAuthorize("hasAnyRole('ADMIN', 'HR_MANAGER', 'RECRUITER')")
    public ResponseEntity<?> recordConsent(@PathVariable String id, @RequestBody Map<String, Boolean> request) {
        try {
            boolean obtained = Boolean.TRUE.equals(request.get("obtained"));
            PsychometricAssessmentConsent consent = consentService.recordConsent(id, obtained);
            return ResponseEntity.ok(consent);
        } catch (RuntimeException e) {
            logger.warn("Failed to record psychometric consent {}: {}", id, e.getMessage());
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }
}
