package com.arthmatic.shumelahire.controller;

import com.arthmatic.shumelahire.entity.Application;
import com.arthmatic.shumelahire.entity.ReferenceCheck;
import com.arthmatic.shumelahire.service.ReferenceCheckService;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The referee-facing side of the in-house reference-check workflow — register #82. Unauthenticated
 * by design, scoped by a single-use opaque token rather than a login; covered by this codebase's
 * existing blanket {@code /api/public/**} permit-all rule in both {@code SecurityConfig} and
 * {@code CognitoSecurityConfig} (confirmed identical in both — no new security-config rule was
 * needed for this plan, unlike the first assumption).
 * <p>
 * Never returns anything beyond the applicant's name/role and the question set — not the
 * applicant's other data, not the referee's own previously-submitted answers on a repeat GET.
 */
@RestController
@RequestMapping("/api/public/reference-checks")
public class PublicReferenceCheckController {

    private static final Logger logger = LoggerFactory.getLogger(PublicReferenceCheckController.class);

    private final ReferenceCheckService referenceCheckService;

    public PublicReferenceCheckController(ReferenceCheckService referenceCheckService) {
        this.referenceCheckService = referenceCheckService;
    }

    @GetMapping("/{token}")
    public ResponseEntity<?> getByToken(@PathVariable String token) {
        return referenceCheckService.findUsableByToken(token)
                .map(referenceCheck -> {
                    Application application = referenceCheck.getApplication();
                    String candidateName = application != null && application.getApplicant() != null
                            && application.getApplicant().getFullName() != null
                            ? application.getApplicant().getFullName() : "the candidate";
                    String jobTitle = application != null && application.getJobTitle() != null
                            ? application.getJobTitle() : "";
                    // HashMap, not Map.of() — this is a public, unauthenticated endpoint over
                    // real tenant data, and Map.of() throws NPE on any single null argument,
                    // which 500s the whole response and gets misread by the referee as an
                    // expired/used link rather than a server error.
                    Map<String, Object> body = new HashMap<>();
                    body.put("candidateName", candidateName);
                    body.put("jobTitle", jobTitle);
                    body.put("refereeName", referenceCheck.getRefereeName());
                    body.put("questions", referenceCheckService.currentQuestions());
                    return ResponseEntity.ok(body);
                })
                .orElseGet(() -> {
                    // Deliberately uniform for not-found, expired, and already-completed — this
                    // endpoint never tells an anonymous caller which one applied.
                    logger.info("Reference-check token lookup failed (not found/expired/completed)");
                    return ResponseEntity.notFound().build();
                });
    }

    @PostMapping("/{token}/submit")
    public ResponseEntity<?> submit(@PathVariable String token, @RequestBody Map<String, List<String>> request) {
        try {
            ReferenceCheck completed = referenceCheckService.submitSelfServiceResponses(token, request.get("answers"));
            return ResponseEntity.ok(Map.of("status", completed.getStatus().name()));
        } catch (IllegalStateException e) {
            return ResponseEntity.notFound().build();
        } catch (RuntimeException e) {
            logger.warn("Failed to submit reference check for token: {}", e.getMessage());
            return ResponseEntity.badRequest().body(Map.of("error", "Something went wrong submitting this form."));
        }
    }
}
