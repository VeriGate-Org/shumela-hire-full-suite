package com.arthmatic.shumelahire.controller;

import com.arthmatic.shumelahire.entity.ReferenceCheck;
import com.arthmatic.shumelahire.security.ActorResolver;
import com.arthmatic.shumelahire.service.ReferenceCheckService;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/**
 * Staff-facing side of the in-house reference-check workflow — register #82. The referee-facing
 * side is {@link PublicReferenceCheckController}.
 */
@RestController
@RequestMapping("/api")
public class ReferenceCheckController {

    private static final Logger logger = LoggerFactory.getLogger(ReferenceCheckController.class);
    private static final int DEFAULT_REMINDER_WINDOW_DAYS = 5;

    @Autowired
    private ReferenceCheckService referenceCheckService;

    @Autowired
    private ActorResolver actorResolver;

    @PostMapping("/applications/{applicationId}/reference-checks")
    @PreAuthorize("hasAnyRole('ADMIN', 'HR_MANAGER', 'RECRUITER', 'HR_ADMINISTRATOR')")
    public ResponseEntity<?> requestReferenceCheck(Authentication authentication,
                                                     @PathVariable String applicationId,
                                                     @RequestBody Map<String, String> request) {
        String refereeName = request.get("refereeName");
        String refereeEmail = request.get("refereeEmail");
        if (refereeName == null || refereeName.isBlank() || refereeEmail == null || refereeEmail.isBlank()) {
            return ResponseEntity.badRequest().body(Map.of("error", "refereeName and refereeEmail are required"));
        }
        try {
            String requestedBy = actorResolver.actingUserId(authentication);
            ReferenceCheck referenceCheck = referenceCheckService.requestAndSend(
                    applicationId, refereeName, refereeEmail,
                    request.get("refereePhone"), request.get("relationshipToApplicant"), requestedBy);
            return ResponseEntity.ok(referenceCheck);
        } catch (RuntimeException e) {
            logger.warn("Failed to request reference check for application {}: {}", applicationId, e.getMessage());
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    @GetMapping("/applications/{applicationId}/reference-checks")
    @PreAuthorize("hasAnyRole('ADMIN', 'HR_MANAGER', 'RECRUITER', 'HIRING_MANAGER', 'HR_ADMINISTRATOR')")
    public ResponseEntity<List<ReferenceCheck>> getReferenceChecks(@PathVariable String applicationId) {
        return ResponseEntity.ok(referenceCheckService.getReferenceChecksForApplication(applicationId));
    }

    /**
     * The current question set, for the staff phone-completion screen. Deliberately not sourced
     * from a {@code ReferenceCheck}'s own {@code responses} — those are empty until completion
     * exists, which is exactly the state this screen is used to resolve. {@code accessToken} is
     * {@code @JsonIgnore} on the entity (never serialized to any response, staff-facing or not),
     * so this is also the only staff-reachable way to get the question text at all.
     */
    @GetMapping("/reference-checks/template/questions")
    @PreAuthorize("hasAnyRole('ADMIN', 'HR_MANAGER', 'RECRUITER', 'HR_ADMINISTRATOR')")
    public ResponseEntity<List<String>> getCurrentQuestions() {
        return ResponseEntity.ok(referenceCheckService.currentQuestions());
    }

    /** Replaces the tenant's question set. Narrower than the read above — editing what every
     *  future reference check asks is a tenant-wide configuration change, not a day-to-day
     *  recruiting action, so it is gated the same way {@code CustomFieldController} gates editing
     *  tenant-wide record configuration. */
    @PutMapping("/reference-checks/template/questions")
    @PreAuthorize("hasAnyRole('ADMIN', 'HR_MANAGER')")
    public ResponseEntity<?> updateQuestions(Authentication authentication,
                                              @RequestBody Map<String, List<String>> request) {
        try {
            String actingUserId = actorResolver.actingUserId(authentication);
            List<String> saved = referenceCheckService.updateQuestions(request.get("questions"), actingUserId);
            return ResponseEntity.ok(Map.of("questions", saved));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    /** The phone-fallback completion — same question set as the self-service form, filled in by
     *  staff live during a call instead of the referee filling it in remotely. */
    @PatchMapping("/reference-checks/{id}/phone-completion")
    @PreAuthorize("hasAnyRole('ADMIN', 'HR_MANAGER', 'RECRUITER', 'HR_ADMINISTRATOR')")
    public ResponseEntity<?> completeByPhone(Authentication authentication,
                                              @PathVariable String id,
                                              @RequestBody Map<String, List<String>> request) {
        try {
            String staffUserId = actorResolver.actingUserId(authentication);
            ReferenceCheck referenceCheck = referenceCheckService.submitPhoneResponses(
                    id, request.get("answers"), staffUserId);
            return ResponseEntity.ok(referenceCheck);
        } catch (IllegalStateException e) {
            return ResponseEntity.status(HttpStatus.CONFLICT).body(Map.of("error", e.getMessage()));
        } catch (RuntimeException e) {
            logger.warn("Failed to record phone completion for reference check {}: {}", id, e.getMessage());
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    /** Self-service links sitting in SENT past the reminder window — staff decide whether to
     *  chase by phone, not an automatic escalation. */
    @GetMapping("/reference-checks/needs-follow-up")
    @PreAuthorize("hasAnyRole('ADMIN', 'HR_MANAGER', 'RECRUITER', 'HR_ADMINISTRATOR')")
    public ResponseEntity<List<ReferenceCheck>> needsFollowUp(
            @RequestParam(defaultValue = "" + DEFAULT_REMINDER_WINDOW_DAYS) int reminderWindowDays) {
        return ResponseEntity.ok(referenceCheckService.needsFollowUp(reminderWindowDays));
    }

    /** Batched, for the pipeline board's Checks-stage card/modal signal — register #84. Mirrors
     *  {@code GET /api/background-checks/summary?applicationIds=...}. */
    @GetMapping("/reference-checks/summary")
    @PreAuthorize("hasAnyRole('ADMIN', 'HR_MANAGER', 'RECRUITER', 'HIRING_MANAGER', 'HR_ADMINISTRATOR')")
    public ResponseEntity<Map<String, ReferenceCheckService.ReferenceCheckSummary>> getSummaries(
            @RequestParam List<String> applicationIds) {
        return ResponseEntity.ok(referenceCheckService.summaryFor(applicationIds));
    }
}
