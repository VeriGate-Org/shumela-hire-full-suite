package com.arthmatic.shumelahire.controller;

import com.arthmatic.shumelahire.entity.PsychometricAssessment;
import com.arthmatic.shumelahire.security.ActorResolver;
import com.arthmatic.shumelahire.service.PsychometricAssessmentService;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/**
 * Psychometric assessments against an application — register #57 follow-up. Refusals
 * ({@code IllegalArgumentException}/{@code IllegalStateException}) are turned into clean 400s by
 * {@code GlobalExceptionHandler}, the same as every other recently-added endpoint in this area.
 */
@RestController
@RequestMapping("/api/psychometric-assessments")
public class PsychometricAssessmentController {

    @Autowired
    private PsychometricAssessmentService assessmentService;

    @Autowired
    private ActorResolver actorResolver;

    @PostMapping
    @PreAuthorize("hasAnyRole('ADMIN', 'HR_MANAGER', 'RECRUITER')")
    public PsychometricAssessment request(Authentication authentication, @RequestBody Map<String, String> request) {
        String actorId = actorResolver.actingUserId(authentication);
        return assessmentService.request(request.get("applicationId"), request.get("consentRequestId"), actorId);
    }

    @PatchMapping("/{id}/schedule")
    @PreAuthorize("hasAnyRole('ADMIN', 'HR_MANAGER', 'RECRUITER')")
    public PsychometricAssessment schedule(Authentication authentication, @PathVariable String id,
                                            @RequestBody Map<String, String> request) {
        String actorId = actorResolver.actingUserId(authentication);
        LocalDateTime scheduledAt = request.get("scheduledAt") == null ? null
                : LocalDateTime.parse(request.get("scheduledAt"));
        return assessmentService.schedule(id, scheduledAt, actorId);
    }

    @PatchMapping("/{id}/start")
    @PreAuthorize("hasAnyRole('ADMIN', 'HR_MANAGER', 'RECRUITER')")
    public PsychometricAssessment start(Authentication authentication, @PathVariable String id) {
        String actorId = actorResolver.actingUserId(authentication);
        return assessmentService.start(id, actorId);
    }

    @PostMapping(value = "/{id}/complete", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize("hasAnyRole('ADMIN', 'HR_MANAGER', 'RECRUITER')")
    public PsychometricAssessment complete(Authentication authentication, @PathVariable String id,
                                            @RequestParam("file") MultipartFile file,
                                            @RequestParam("recommendation") String recommendation,
                                            @RequestParam(value = "score", required = false) Integer score) {
        String actorId = actorResolver.actingUserId(authentication);
        return assessmentService.complete(id, file, recommendation, score, actorId);
    }

    @PatchMapping("/{id}/cancel")
    @PreAuthorize("hasAnyRole('ADMIN', 'HR_MANAGER', 'RECRUITER')")
    public PsychometricAssessment cancel(Authentication authentication, @PathVariable String id,
                                          @RequestBody Map<String, String> request) {
        String actorId = actorResolver.actingUserId(authentication);
        return assessmentService.cancel(id, request.get("reason"), actorId);
    }

    @GetMapping("/applications/{applicationId}")
    @PreAuthorize("hasAnyRole('ADMIN', 'HR_MANAGER', 'RECRUITER', 'HIRING_MANAGER')")
    public List<PsychometricAssessment> getForApplication(@PathVariable String applicationId) {
        return assessmentService.getForApplication(applicationId);
    }

    /** Batched, for the pipeline board's Checks-stage card/modal signal — register #84. Mirrors
     *  {@code GET /api/background-checks/summary?applicationIds=...}. */
    @GetMapping("/summary")
    @PreAuthorize("hasAnyRole('ADMIN', 'HR_MANAGER', 'RECRUITER', 'HIRING_MANAGER')")
    public Map<String, PsychometricAssessmentService.PsychometricSummary> getSummaries(
            @RequestParam List<String> applicationIds) {
        return assessmentService.summaryFor(applicationIds);
    }
}
