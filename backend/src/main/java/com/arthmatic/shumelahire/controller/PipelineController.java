package com.arthmatic.shumelahire.controller;

import com.arthmatic.shumelahire.dto.ErrorResponse;
import com.arthmatic.shumelahire.dto.PipelineAnalyticsResponse;
import com.arthmatic.shumelahire.entity.*;
import com.arthmatic.shumelahire.service.PipelineService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;

@RestController
@RequestMapping("/api/pipeline")
@PreAuthorize("hasAnyRole('ADMIN', 'HR_MANAGER', 'RECRUITER', 'HIRING_MANAGER')")
public class PipelineController {

    @Autowired
    private PipelineService pipelineService;

    /** The signed-in user, falling back to a claimed id only where the principal cannot be resolved. */
    private String actor(Authentication authentication, String claimed) {
        return actorResolver.userId(authentication).orElse(claimed);
    }

    // Transition operations
    //
    // A refused transition is an ANSWER, not a failure: the pipeline rules exist to be seen. These
    // endpoints therefore return the refusal reason in the body. They previously returned an empty
    // 400, so a caller could only report "HTTP 400" — a governance control that looks like a bug is
    // worse than no control at all.
    @PostMapping("/applications/{applicationId}/move")
    public ResponseEntity<?> moveApplicationToStage(
            @PathVariable String applicationId,
            @RequestParam PipelineStage targetStage,
            @RequestParam(required = false) String reason,
            @RequestParam(required = false) String notes,
            @RequestParam String performedBy) {

        try {
            PipelineTransition transition = pipelineService.moveApplicationToStage(
                applicationId, targetStage, reason, notes, performedBy);
            return ResponseEntity.ok(transition);
        } catch (IllegalArgumentException e) {
            return ResponseEntity.notFound().build();
        } catch (IllegalStateException e) {
            return ResponseEntity.badRequest().body(new ErrorResponse(e.getMessage()));
        }
    }

    @PostMapping("/applications/{applicationId}/progress")
    public ResponseEntity<?> progressToNextStage(
            @PathVariable String applicationId,
            @RequestParam(required = false) String reason,
            @RequestParam(required = false) String notes,
            @RequestParam String performedBy) {

        try {
            PipelineTransition transition = pipelineService.progressToNextStage(
                applicationId, reason, notes, performedBy);
            return ResponseEntity.ok(transition);
        } catch (IllegalArgumentException e) {
            return ResponseEntity.notFound().build();
        } catch (IllegalStateException e) {
            return ResponseEntity.badRequest().body(new ErrorResponse(e.getMessage()));
        }
    }

    /**
     * End a candidacy at a named terminal stage.
     *
     * <p>Register #131 is the first caller this endpoint has had in the product. It existed, was
     * properly gated by the class rule, and was reached only by its own tests — which is why it
     * still asked the client to assert who was doing the rejecting. {@code rejectedBy} is now
     * optional and the actor comes from the authenticated principal, the same correction made to
     * the job-posting delete in register #126.
     *
     * <p>The reason is required, and this is the half of no-show handling that needs one: recording
     * that somebody did not attend is an observation, but ending their candidacy because of it is a
     * judgement, and every rejection has carried a reason since #126.
     */
    @PostMapping("/applications/{applicationId}/reject")
    public ResponseEntity<?> rejectApplication(
            @PathVariable String applicationId,
            @RequestParam PipelineStage rejectionStage,
            @RequestParam String reason,
            @RequestParam(required = false) String notes,
            @RequestParam(required = false) String rejectedBy,
            // Register #133: required when the stage is DUPLICATE, refused otherwise. Validated in
            // the service against the applicant, so a mis-typed id cannot end an unrelated
            // candidacy.
            @RequestParam(required = false) String duplicateOfApplicationId,
            Authentication authentication) {

        try {
            PipelineTransition transition = pipelineService.rejectApplication(
                applicationId, rejectionStage, reason, notes, actor(authentication, rejectedBy),
                duplicateOfApplicationId);
            return ResponseEntity.ok(transition);
        } catch (IllegalArgumentException e) {
            return ResponseEntity.notFound().build();
        } catch (IllegalStateException e) {
            return ResponseEntity.badRequest().body(new ErrorResponse(e.getMessage()));
        }
    }

    /**
     * Undo a duplicate marking.
     *
     * <p>Register #136. <b>ADMIN only</b>, and narrower than the class rule deliberately: this is an
     * exceptional correction that un-ends a candidacy, not routine pipeline work. It is also the
     * only reversible ending — an ordinary rejection stays terminal, which is the point of #126.
     */
    @PostMapping("/applications/{applicationId}/reverse-duplicate")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<?> reverseDuplicate(
            @PathVariable String applicationId,
            @RequestParam String reason,
            Authentication authentication) {

        try {
            return ResponseEntity.ok(pipelineService.reverseDuplicate(
                    applicationId, reason, actor(authentication, null)));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(new ErrorResponse(e.getMessage()));
        } catch (IllegalStateException e) {
            return ResponseEntity.badRequest().body(new ErrorResponse(e.getMessage()));
        }
    }

    @PostMapping("/applications/{applicationId}/withdraw")
    public ResponseEntity<?> withdrawApplication(
            @PathVariable String applicationId,
            @RequestParam String reason,
            @RequestParam(required = false) String notes,
            @RequestParam String withdrawnBy) {

        try {
            PipelineTransition transition = pipelineService.withdrawApplication(
                applicationId, reason, notes, withdrawnBy);
            return ResponseEntity.ok(transition);
        } catch (IllegalArgumentException e) {
            return ResponseEntity.notFound().build();
        } catch (IllegalStateException e) {
            return ResponseEntity.badRequest().body(new ErrorResponse(e.getMessage()));
        }
    }

    /**
     * Correct applications whose status and stage were left disagreeing before board moves updated
     * both. Reports what it would change unless {@code apply=true}.
     * POST /api/pipeline/repair-status
     */
    @PostMapping("/repair-status")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<com.arthmatic.shumelahire.service.StatusStageRepairService.Result> repairStatus(
            @RequestParam(defaultValue = "false") boolean apply,
            org.springframework.security.core.Authentication authentication) {
        return ResponseEntity.ok(statusStageRepairService.repair(
                apply, actorResolver.userId(authentication).orElse("SYSTEM")));
    }

    @Autowired
    private com.arthmatic.shumelahire.service.StatusStageRepairService statusStageRepairService;

    // Query operations
    @GetMapping("/applications/{applicationId}/timeline")
    @PreAuthorize("hasAnyRole('ADMIN', 'HR_MANAGER', 'RECRUITER', 'HIRING_MANAGER', 'HR_ADMINISTRATOR')")
    public ResponseEntity<List<PipelineTransition>> getApplicationTimeline(@PathVariable String applicationId) {
        List<PipelineTransition> timeline = pipelineService.getApplicationTimeline(applicationId);
        return ResponseEntity.ok(timeline);
    }

    @GetMapping("/applications/{applicationId}/latest-transition")
    public ResponseEntity<PipelineTransition> getLatestTransition(@PathVariable String applicationId) {
        Optional<PipelineTransition> transition = pipelineService.getLatestTransition(applicationId);
        return transition.map(ResponseEntity::ok).orElse(ResponseEntity.notFound().build());
    }

    /**
     * Card decoration for a page of the board, keyed by application id.
     * GET /api/pipeline/board-cards?applicationIds=a,b,c
     *
     * <p>Legal moves, offer state and interview state in one round trip. The board previously
     * issued one request per card for offers and another per card for interviews, so a
     * hundred-candidate board made two hundred requests on load — while the same file already used
     * the batch shape correctly for background checks.
     *
     * <p>An application id that does not resolve is omitted rather than returned empty, so the
     * caller can tell "nowhere left to move" from "no such application".
     */
    @GetMapping("/board-cards")
    public ResponseEntity<?> getBoardCards(@RequestParam List<String> applicationIds) {
        try {
            return ResponseEntity.ok(pipelineService.getBoardCards(applicationIds));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("message", e.getMessage()));
        }
    }

    @GetMapping("/applications/{applicationId}/available-transitions")
    public ResponseEntity<List<PipelineStage>> getAvailableTransitions(@PathVariable String applicationId) {
        try {
            List<PipelineStage> stages = pipelineService.getAvailableTransitions(applicationId);
            return ResponseEntity.ok(stages);
        } catch (IllegalArgumentException e) {
            return ResponseEntity.notFound().build();
        }
    }

    @GetMapping("/recent-activity")
    public ResponseEntity<List<PipelineTransition>> getRecentActivity(
            @RequestParam(defaultValue = "24") int hours,
            @RequestParam(defaultValue = "50") int limit) {
        
        List<PipelineTransition> activity = pipelineService.getRecentActivity(hours, limit);
        return ResponseEntity.ok(activity);
    }

    @Autowired
    private com.arthmatic.shumelahire.security.ActorResolver actorResolver;

    @Autowired
    private com.arthmatic.shumelahire.service.OwnWork ownWork;

    // Analytics endpoints
    @GetMapping("/analytics")
    public ResponseEntity<PipelineAnalyticsResponse> getPipelineAnalytics(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime startDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime endDate,
            @RequestParam(defaultValue = "false") boolean mine,
            org.springframework.security.core.Authentication authentication) {
        
        // Default to last 30 days if no dates provided
        if (startDate == null) {
            startDate = LocalDateTime.now().minusDays(30);
        }
        if (endDate == null) {
            endDate = LocalDateTime.now();
        }
        
        String ownerId = actorResolver.ownerFilter(mine, authentication);
        PipelineAnalyticsResponse analytics = ownerId == null
                ? pipelineService.getPipelineAnalytics(startDate, endDate)
                : pipelineService.getPipelineAnalytics(startDate, endDate, ownWork.applicationIdsOf(ownerId));
        return ResponseEntity.ok(analytics);
    }

    @GetMapping("/analytics/bottlenecks")
    public ResponseEntity<Map<String, Object>> getBottleneckAnalysis(
            @RequestParam(defaultValue = "7") int thresholdDays,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime startDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime endDate) {
        
        if (startDate == null) {
            startDate = LocalDateTime.now().minusDays(90);
        }
        if (endDate == null) {
            endDate = LocalDateTime.now();
        }
        
        Map<String, Object> analysis = pipelineService.getBottleneckAnalysis(thresholdDays, startDate, endDate);
        return ResponseEntity.ok(analysis);
    }

    @GetMapping("/analytics/rejections")
    public ResponseEntity<Map<String, Object>> getRejectionAnalysis(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime startDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime endDate) {
        
        if (startDate == null) {
            startDate = LocalDateTime.now().minusDays(90);
        }
        if (endDate == null) {
            endDate = LocalDateTime.now();
        }
        
        Map<String, Object> analysis = pipelineService.getRejectionAnalysis(startDate, endDate);
        return ResponseEntity.ok(analysis);
    }

    @GetMapping("/analytics/withdrawals")
    public ResponseEntity<Map<String, Object>> getWithdrawalAnalysis(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime startDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime endDate) {
        
        if (startDate == null) {
            startDate = LocalDateTime.now().minusDays(90);
        }
        if (endDate == null) {
            endDate = LocalDateTime.now();
        }
        
        Map<String, Object> analysis = pipelineService.getWithdrawalAnalysis(startDate, endDate);
        return ResponseEntity.ok(analysis);
    }

    @GetMapping("/analytics/departments")
    public ResponseEntity<Map<String, Object>> getDepartmentPipelineStats(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime startDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime endDate) {
        
        if (startDate == null) {
            startDate = LocalDateTime.now().minusDays(90);
        }
        if (endDate == null) {
            endDate = LocalDateTime.now();
        }
        
        Map<String, Object> stats = pipelineService.getDepartmentPipelineStats(startDate, endDate);
        return ResponseEntity.ok(stats);
    }

    @GetMapping("/analytics/job-postings/{jobPostingId}")
    public ResponseEntity<Map<String, Object>> getJobPostingPipelineStats(
            @PathVariable String jobPostingId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime startDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime endDate) {
        
        if (startDate == null) {
            startDate = LocalDateTime.now().minusDays(90);
        }
        if (endDate == null) {
            endDate = LocalDateTime.now();
        }
        
        Map<String, Object> stats = pipelineService.getJobPostingPipelineStats(jobPostingId, startDate, endDate);
        return ResponseEntity.ok(stats);
    }

    @GetMapping("/analytics/transition-types")
    public ResponseEntity<Map<String, Object>> getTransitionTypeStatistics(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime startDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime endDate) {
        
        if (startDate == null) {
            startDate = LocalDateTime.now().minusDays(30);
        }
        if (endDate == null) {
            endDate = LocalDateTime.now();
        }
        
        Map<String, Object> stats = pipelineService.getTransitionTypeStatistics(startDate, endDate);
        return ResponseEntity.ok(stats);
    }

    @GetMapping("/analytics/user-activity")
    public ResponseEntity<Map<String, Object>> getUserActivityStatistics(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime startDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime endDate) {
        
        if (startDate == null) {
            startDate = LocalDateTime.now().minusDays(30);
        }
        if (endDate == null) {
            endDate = LocalDateTime.now();
        }
        
        Map<String, Object> stats = pipelineService.getUserActivityStatistics(startDate, endDate);
        return ResponseEntity.ok(stats);
    }

    @GetMapping("/analytics/regressions")
    public ResponseEntity<List<PipelineAnalyticsResponse.Regression>> getRegressionAnalysis(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime startDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime endDate) {
        
        if (startDate == null) {
            startDate = LocalDateTime.now().minusDays(90);
        }
        if (endDate == null) {
            endDate = LocalDateTime.now();
        }
        
        List<PipelineAnalyticsResponse.Regression> regressions = pipelineService.getRegressionAnalysis(startDate, endDate);
        return ResponseEntity.ok(regressions);
    }

    // Stage management
    @GetMapping("/stages")
    public ResponseEntity<PipelineStage[]> getAllStages() {
        return ResponseEntity.ok(PipelineStage.values());
    }

    @GetMapping("/stages/active")
    public ResponseEntity<PipelineStage[]> getActiveStages() {
        return ResponseEntity.ok(PipelineStage.getActiveStages());
    }

    @GetMapping("/stages/terminal")
    public ResponseEntity<PipelineStage[]> getTerminalStages() {
        return ResponseEntity.ok(PipelineStage.getTerminalStages());
    }

    @GetMapping("/stages/ordered")
    public ResponseEntity<PipelineStage[]> getOrderedStages() {
        return ResponseEntity.ok(PipelineStage.getOrderedStages());
    }

    // Transition types
    @GetMapping("/transition-types")
    public ResponseEntity<TransitionType[]> getTransitionTypes() {
        return ResponseEntity.ok(TransitionType.values());
    }

    // Stuck applications
    @GetMapping("/stuck-applications")
    public ResponseEntity<List<Application>> getStuckApplications(
            @RequestParam PipelineStage stage,
            @RequestParam(defaultValue = "7") int days) {
        
        List<Application> stuckApplications = pipelineService.getApplicationsStuckInStage(stage, days);
        return ResponseEntity.ok(stuckApplications);
    }

    // Automated transitions
    @PostMapping("/applications/{applicationId}/auto-progress")
    public ResponseEntity<PipelineTransition> automateProgressionFromInterview(
            @PathVariable String applicationId,
            @RequestParam String interviewId,
            @RequestParam PipelineStage targetStage,
            @RequestParam InterviewRecommendation recommendation) {
        
        try {
            PipelineTransition transition = pipelineService.automateTransitionFromInterview(
                applicationId, interviewId, targetStage, recommendation);
            return ResponseEntity.ok(transition);
        } catch (IllegalArgumentException e) {
            return ResponseEntity.notFound().build();
        } catch (IllegalStateException e) {
            return ResponseEntity.badRequest().build();
        }
    }

    // Health check
    @GetMapping("/health")
    public ResponseEntity<Map<String, String>> healthCheck() {
        Map<String, String> health = Map.of(
            "status", "healthy",
            "service", "Pipeline Management",
            "timestamp", LocalDateTime.now().toString()
        );
        return ResponseEntity.ok(health);
    }

    // Error handling
    @ExceptionHandler(Exception.class)
    public ResponseEntity<Map<String, String>> handleException(Exception e) {
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(Map.of("error", e.getMessage()));
    }
}
