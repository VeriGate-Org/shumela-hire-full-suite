package com.arthmatic.shumelahire.controller;

import com.arthmatic.shumelahire.dto.VerificationSummaryDTO;
import com.arthmatic.shumelahire.entity.Application;
import com.arthmatic.shumelahire.entity.BackgroundCheck;
import com.arthmatic.shumelahire.entity.BackgroundCheckType;
import com.arthmatic.shumelahire.entity.JobPosting;
import com.arthmatic.shumelahire.repository.ApplicationDataRepository;
import com.arthmatic.shumelahire.repository.BackgroundCheckDataRepository;
import com.arthmatic.shumelahire.security.ActorResolver;
import com.arthmatic.shumelahire.service.BackgroundCheckService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.*;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import com.arthmatic.shumelahire.annotation.FeatureGate;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/background-checks")
@FeatureGate("BACKGROUND_CHECKS")
/*
 * Authorisation note — corrected 23 August 2026.
 *
 * Every method here was gated on hasAnyRole('ADMIN', 'RECRUITER', 'TA_MANAGER'). TA_MANAGER is not
 * a role this system has: the vocabulary is ADMIN, HR_MANAGER, RECRUITER, HIRING_MANAGER,
 * INTERVIEWER, EMPLOYEE, EXECUTIVE, APPLICANT. So one of the three named roles could never match,
 * and the gate silently admitted two — excluding HR_MANAGER entirely, and excluding the hiring
 * manager who owns the vacancy from seeing verification results on her own candidate.
 *
 * The split below is deliberate rather than simply widening: reading a result is not the same act
 * as commissioning one. Each check costs money (R45-R200 through the provider catalogue), so
 * initiating and cancelling stay with the roles that own the recruitment process, while the hiring
 * manager can see the outcome. That is also the more defensible story: the recruitment function
 * commissions the screening, the hiring manager sees what came back.
 *
 * Two other controllers still gate on the phantom role — RecruitmentLifecycleController and
 * SapPayrollController. Left alone here because neither is exercised by the demonstration and a
 * blind widen is worse than a known gap.
 */
public class BackgroundCheckController {

    private static final Logger logger = LoggerFactory.getLogger(BackgroundCheckController.class);

    @Autowired
    private BackgroundCheckService backgroundCheckService;

    @Autowired
    private BackgroundCheckDataRepository backgroundCheckRepository;

    @Autowired
    private ApplicationDataRepository applicationRepository;

    @Autowired
    private com.arthmatic.shumelahire.service.ApplicationJobPostingResolver jobPostingResolver;

    @Autowired
    private com.arthmatic.shumelahire.service.VerificationReportService verificationReportService;

    @Autowired
    private ActorResolver actorResolver;

    /**
     * Initiate a background check for an application — every one of the role's required check
     * types in a single request, never a hand-picked subset. Consent is not a field in this
     * request any more: the service refuses (as a clean 400, via the global handler) unless the
     * candidate's {@code DOTS_BACKGROUND_CHECK} consent is already signed.
     */
    @PostMapping("/applications/{applicationId}/initiate")
    @PreAuthorize("hasAnyRole('ADMIN', 'HR_MANAGER', 'RECRUITER', 'HR_ADMINISTRATOR')")
    public ResponseEntity<BackgroundCheck> initiateCheck(
            Authentication authentication,
            @PathVariable String applicationId,
            @RequestBody Map<String, Object> request) {

        String candidateName = (String) request.get("candidateName");
        String candidateEmail = (String) request.get("candidateEmail");

        @SuppressWarnings("unchecked")
        List<String> rawCheckTypes = (List<String>) request.get("checkTypes");

        if (rawCheckTypes == null || rawCheckTypes.isEmpty()) {
            return ResponseEntity.badRequest().build();
        }

        // Register #58: previously any non-empty list of strings was accepted and submitted to
        // the provider verbatim — a typo or a stale client value would silently become a real
        // screening request rather than being rejected.
        List<BackgroundCheckType> checkTypes;
        try {
            checkTypes = rawCheckTypes.stream().map(BackgroundCheckType::valueOf).toList();
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().build();
        }

        // No candidateIdNumber here — the service resolves it from the candidate's own stored
        // profile and refuses outright (IllegalArgumentException, caught by the global handler as
        // a 400) when nothing is on file.
        BackgroundCheck check = backgroundCheckService.initiateCheck(
                applicationId, candidateName, candidateEmail,
                checkTypes, actorResolver.actingUserId(authentication));

        return ResponseEntity.status(HttpStatus.CREATED).body(check);
    }

    /**
     * Get the status of a background check.
     */
    @GetMapping("/{referenceId}/status")
    @PreAuthorize("hasAnyRole('ADMIN', 'HR_MANAGER', 'RECRUITER', 'HIRING_MANAGER', 'HR_ADMINISTRATOR')")
    public ResponseEntity<BackgroundCheck> getStatus(@PathVariable String referenceId) {
        BackgroundCheck check = backgroundCheckService.getCheckStatus(referenceId);
        return ResponseEntity.ok(check);
    }

    /**
     * Get the results of a completed background check.
     */
    @GetMapping("/{referenceId}/results")
    @PreAuthorize("hasAnyRole('ADMIN', 'HR_MANAGER', 'RECRUITER', 'HIRING_MANAGER', 'HR_ADMINISTRATOR')")
    public ResponseEntity<BackgroundCheck> getResults(@PathVariable String referenceId) {
        BackgroundCheck check = backgroundCheckService.getCheckResults(referenceId);
        return ResponseEntity.ok(check);
    }

    /**
     * Download the verification report PDF.
     *
     * <p>Provider first, own render second. The provider's own PDF is preferred when it can be
     * had, but it requires an {@code externalScreeningId} and a reachable provider account —
     * neither of which holds for a check recorded via webhook, seeded into a tenant, or completed
     * before the provider integration went live. Previously each of those threw, so the button
     * returned a 500 while the results it summarises were on screen directly above it.
     *
     * <p>The fallback renders from the stored record, so a report is always available for a check
     * this system holds results for. It never fabricates: an unrecorded per-check result prints as
     * "Not recorded", not as a pass.
     */
    @GetMapping("/{referenceId}/report")
    @PreAuthorize("hasAnyRole('ADMIN', 'HR_MANAGER', 'RECRUITER', 'HIRING_MANAGER', 'HR_ADMINISTRATOR')")
    public ResponseEntity<byte[]> downloadReport(@PathVariable String referenceId) {
        BackgroundCheck check = backgroundCheckRepository.findByReferenceId(referenceId).orElse(null);
        if (check == null) {
            return ResponseEntity.notFound().build();
        }

        byte[] report = null;

        if (check.getExternalScreeningId() != null && !check.getExternalScreeningId().isBlank()) {
            try {
                report = backgroundCheckService.downloadReport(referenceId);
            } catch (Exception e) {
                // A provider outage must not deny the user the findings we already hold.
                logger.warn("Provider report unavailable for {} ({}), rendering from stored results",
                        referenceId, e.getMessage());
            }
        }

        if (report == null || report.length == 0) {
            try {
                report = verificationReportService.generateReport(
                        check, backgroundCheckService.getAvailableCheckTypes());
            } catch (Exception e) {
                logger.error("Failed to render verification report for {}: {}", referenceId, e.getMessage(), e);
                return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).build();
            }
        }

        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_PDF);
        headers.setContentDisposition(ContentDisposition.attachment()
                .filename("verification-report-" + referenceId + ".pdf")
                .build());

        return new ResponseEntity<>(report, headers, HttpStatus.OK);
    }

    /**
     * Handle incoming webhook events from the verification provider.
     */
    @PostMapping("/webhook")
    public ResponseEntity<Void> handleWebhook(@RequestBody Map<String, Object> event) {
        logger.info("Received background check webhook event: {}", event.get("eventType"));
        backgroundCheckService.handleWebhookEvent(event);
        return ResponseEntity.ok().build();
    }

    /**
     * Cancel a background check.
     */
    @PostMapping("/{referenceId}/cancel")
    @PreAuthorize("hasAnyRole('ADMIN', 'HR_MANAGER', 'RECRUITER', 'HR_ADMINISTRATOR')")
    public ResponseEntity<BackgroundCheck> cancelCheck(
            @PathVariable String referenceId,
            @RequestBody(required = false) Map<String, String> request) {
        String reason = request != null ? request.get("reason") : "Cancelled by user";
        BackgroundCheck check = backgroundCheckService.cancelCheck(referenceId, reason);
        return ResponseEntity.ok(check);
    }

    /**
     * Get available check types from the verification provider.
     */
    @GetMapping("/check-types")
    @PreAuthorize("hasAnyRole('ADMIN', 'HR_MANAGER', 'RECRUITER', 'HIRING_MANAGER', 'HR_ADMINISTRATOR')")
    public ResponseEntity<List<Map<String, Object>>> getCheckTypes() {
        return ResponseEntity.ok(backgroundCheckService.getAvailableCheckTypes());
    }

    /**
     * Get required check types for an application's job posting.
     */
    @GetMapping("/applications/{applicationId}/required-check-types")
    @PreAuthorize("hasAnyRole('ADMIN', 'HR_MANAGER', 'RECRUITER', 'HIRING_MANAGER', 'HR_ADMINISTRATOR')")
    public ResponseEntity<Map<String, Object>> getRequiredCheckTypes(@PathVariable String applicationId) {
        Application application = applicationRepository.findById(applicationId)
                .orElseThrow(() -> new IllegalArgumentException("Application not found: " + applicationId));

        // Resolved, not read straight off the relation: on DynamoDB it is never hydrated, so this
        // endpoint returned HTTP 500 ("because \"jobPosting\" is null") on every application and the
        // Verification panel showed an error instead of the outstanding checks.
        JobPosting jobPosting = jobPostingResolver.resolve(application).orElse(null);
        Map<String, Object> result = new java.util.HashMap<>();
        // An application with no posting is a real state, not an error — answer "nothing required".
        result.put("requiredCheckTypes", jobPosting != null ? jobPosting.getRequiredCheckTypes() : null);
        result.put("enforceCheckCompletion", jobPosting != null && Boolean.TRUE.equals(jobPosting.getEnforceCheckCompletion()));
        return ResponseEntity.ok(result);
    }

    /**
     * Get verification summaries for multiple applications (batch).
     */
    @GetMapping("/summary")
    @PreAuthorize("hasAnyRole('ADMIN', 'HR_MANAGER', 'RECRUITER', 'HIRING_MANAGER', 'HR_ADMINISTRATOR')")
    public ResponseEntity<Map<String, VerificationSummaryDTO>> getVerificationSummaries(
            @RequestParam List<String> applicationIds) {
        Map<String, VerificationSummaryDTO> summaries = backgroundCheckService.getVerificationSummaries(applicationIds);
        return ResponseEntity.ok(summaries);
    }

    /**
     * Get all background checks for an application.
     */
    @GetMapping("/applications/{applicationId}")
    @PreAuthorize("hasAnyRole('ADMIN', 'HR_MANAGER', 'RECRUITER', 'HIRING_MANAGER', 'HR_ADMINISTRATOR')")
    public ResponseEntity<List<BackgroundCheck>> getByApplication(@PathVariable String applicationId) {
        List<BackgroundCheck> checks = backgroundCheckRepository.findByApplicationIdOrderByCreatedAtDesc(applicationId);
        return ResponseEntity.ok(checks);
    }
}
