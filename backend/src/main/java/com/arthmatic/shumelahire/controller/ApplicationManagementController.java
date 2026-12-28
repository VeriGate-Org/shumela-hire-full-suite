package com.arthmatic.shumelahire.controller;

import com.arthmatic.shumelahire.dto.ErrorResponse;
import com.arthmatic.shumelahire.entity.ApplicationStatus;
import com.arthmatic.shumelahire.entity.PipelineStage;
import com.arthmatic.shumelahire.entity.User;
import com.arthmatic.shumelahire.repository.UserDataRepository;
import com.arthmatic.shumelahire.security.ActorResolver;
import com.arthmatic.shumelahire.service.ApplicationManagementService;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * REST Controller for Application Management Console
 */
@RestController
@RequestMapping("/api/applications/manage")
public class ApplicationManagementController {

    private final ApplicationManagementService applicationManagementService;
    private final UserDataRepository userRepository;
    private final ActorResolver actorResolver;

    public ApplicationManagementController(ApplicationManagementService applicationManagementService,
                                           UserDataRepository userRepository,
                                           ActorResolver actorResolver) {
        this.applicationManagementService = applicationManagementService;
        this.userRepository = userRepository;
        this.actorResolver = actorResolver;
    }

    /**
     * Every application under a job posting linked to a requisition the calling Hiring Manager is
     * assigned to — additive alongside {@link #searchApplications}, which stays tenant-wide for
     * every role.
     * GET /api/applications/manage/mine
     */
    @GetMapping("/mine")
    @PreAuthorize("hasAnyRole('HIRING_MANAGER', 'ADMIN')")
    public ResponseEntity<?> getMyApplications(Authentication authentication) {
        String hiringManagerId = actorResolver.userId(authentication).orElse(null);
        if (hiringManagerId == null) {
            return ResponseEntity.ok(List.of());
        }
        return ResponseEntity.ok(applicationManagementService.getMyApplications(hiringManagerId));
    }

    /**
     * Advanced search for applications with filtering
     * GET /api/applications/manage/search. {@code mine=true} keeps only applications to vacancies
     * the caller raised or is assigned to.
     */
    @GetMapping("/search")
    @PreAuthorize("hasAnyRole('ADMIN', 'HR_MANAGER', 'RECRUITER', 'HIRING_MANAGER', 'HR_ADMINISTRATOR')")
    public ResponseEntity<?> searchApplications(
            @RequestParam(required = false) String searchTerm,
            @RequestParam(required = false) List<ApplicationStatus> statuses,
            @RequestParam(required = false) List<String> departments,
            @RequestParam(required = false) String jobTitle,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime dateFrom,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime dateTo,
            @RequestParam(required = false) Integer minRating,
            @RequestParam(required = false) Integer maxRating,
            @RequestParam(defaultValue = "false") boolean mine,
            Authentication authentication,
            @RequestParam(defaultValue = "submittedAt") String sortBy,
            @RequestParam(defaultValue = "desc") String sortDirection,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {

        String ownerId = actorResolver.ownerFilter(mine, authentication);
        try {
            Sort.Direction direction = Sort.Direction.fromString(sortDirection);
            Sort sort = Sort.by(direction, sortBy);
            Pageable pageable = PageRequest.of(page, size, sort);

            var searchResults = applicationManagementService.searchApplications(
                searchTerm, statuses, departments, jobTitle,
                dateFrom, dateTo, minRating, maxRating,
                sortBy, sortDirection, pageable, ownerId
            );

            Map<String, Object> response = new HashMap<>();
            response.put("content", searchResults.getContent());
            response.put("page", searchResults.getNumber());
            response.put("size", searchResults.getSize());
            response.put("totalElements", searchResults.getTotalElements());
            response.put("totalPages", searchResults.getTotalPages());
            response.put("first", searchResults.isFirst());
            response.put("last", searchResults.isLast());

            return ResponseEntity.ok(response);

        } catch (Exception e) {
            return ResponseEntity.badRequest()
                .body(new ErrorResponse("Search failed: " + e.getMessage()));
        }
    }

    /**
     * Bulk update application status
     * PUT /api/applications/manage/bulk/status
     */
    /**
     * Register #135: the actor for a bulk action, from the principal rather than the body.
     *
     * <p>These four endpoints read a bare {@code Map} and had no {@code Authentication} at all, so
     * there was nobody to attribute an audit entry to — which is part of why they wrote none.
     */
    private String actor(Authentication authentication) {
        return actorResolver.userId(authentication).orElse(null);
    }

    @PutMapping("/bulk/status")
    @PreAuthorize("hasAnyRole('ADMIN', 'HR_MANAGER')")
    public ResponseEntity<?> bulkUpdateStatus(@RequestBody Map<String, Object> request,
                                              Authentication authentication) {
        try {
            @SuppressWarnings("unchecked")
            List<String> applicationIds = ((List<?>) request.get("applicationIds")).stream()
                .map(Object::toString).collect(java.util.stream.Collectors.toList());
            String statusName = (String) request.get("status");
            String reason = (String) request.get("reason");

            ApplicationStatus status = ApplicationStatus.valueOf(statusName);

            var result = applicationManagementService.bulkUpdateStatus(applicationIds, status, reason,
                    actor(authentication));
            return ResponseEntity.ok(result);

        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest()
                .body(new ErrorResponse("Invalid status: " + e.getMessage()));
        } catch (Exception e) {
            return ResponseEntity.badRequest()
                .body(new ErrorResponse("Bulk update failed: " + e.getMessage()));
        }
    }

    /**
     * Bulk assign pipeline stage
     * PUT /api/applications/manage/bulk/pipeline-stage
     */
    @PutMapping("/bulk/pipeline-stage")
    @PreAuthorize("hasAnyRole('ADMIN', 'HR_MANAGER')")
    public ResponseEntity<?> bulkAssignPipelineStage(@RequestBody Map<String, Object> request,
                                                     Authentication authentication) {
        try {
            @SuppressWarnings("unchecked")
            List<String> applicationIds = ((List<?>) request.get("applicationIds")).stream()
                .map(Object::toString).collect(java.util.stream.Collectors.toList());
            String stageName = (String) request.get("pipelineStage");

            PipelineStage stage = PipelineStage.valueOf(stageName);

            var result = applicationManagementService.bulkAssignPipelineStage(applicationIds, stage,
                    actor(authentication));
            return ResponseEntity.ok(result);

        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest()
                .body(new ErrorResponse("Invalid pipeline stage: " + e.getMessage()));
        } catch (Exception e) {
            return ResponseEntity.badRequest()
                .body(new ErrorResponse("Bulk pipeline stage assignment failed: " + e.getMessage()));
        }
    }

    /**
     * Bulk rate applications
     * PUT /api/applications/manage/bulk/rating
     */
    @PutMapping("/bulk/rating")
    @PreAuthorize("hasAnyRole('ADMIN', 'HR_MANAGER', 'RECRUITER')")
    public ResponseEntity<?> bulkRateApplications(@RequestBody Map<String, Object> request,
                                                  Authentication authentication) {
        try {
            @SuppressWarnings("unchecked")
            Map<String, Integer> ratings = (Map<String, Integer>) request.get("ratings");

            var result = applicationManagementService.bulkRateApplications(ratings, actor(authentication));
            return ResponseEntity.ok(result);

        } catch (Exception e) {
            return ResponseEntity.badRequest()
                .body(new ErrorResponse("Bulk rating failed: " + e.getMessage()));
        }
    }

    /**
     * Bulk add screening notes
     * PUT /api/applications/manage/bulk/screening-notes
     */
    @PutMapping("/bulk/screening-notes")
    @PreAuthorize("hasAnyRole('ADMIN', 'HR_MANAGER', 'RECRUITER')")
    public ResponseEntity<?> bulkAddScreeningNotes(@RequestBody Map<String, Object> request,
                                                    Authentication authentication) {
        try {
            @SuppressWarnings("unchecked")
            List<String> applicationIds = ((List<?>) request.get("applicationIds")).stream()
                .map(Object::toString).collect(java.util.stream.Collectors.toList());
            String notes = (String) request.get("notes");

            if (notes == null || notes.trim().isEmpty()) {
                return ResponseEntity.badRequest()
                    .body(new ErrorResponse("Notes cannot be empty"));
            }

            if (notes.length() > 2000) {
                return ResponseEntity.badRequest()
                    .body(new ErrorResponse("Screening notes must not exceed 2000 characters"));
            }

            var result = applicationManagementService.bulkAddScreeningNotes(applicationIds, notes,
                    actor(authentication));
            return ResponseEntity.ok(result);

        } catch (Exception e) {
            return ResponseEntity.badRequest()
                .body(new ErrorResponse("Bulk screening notes update failed: " + e.getMessage()));
        }
    }

    /**
     * Append a screening note to one application.
     * POST /api/applications/manage/{applicationId}/screening-notes
     *
     * <p>Until now the only way to write a note was the bulk endpoint, which meant the recruiter
     * screens where a view is actually formed — Applied and Screening — had nowhere to record one.
     * A single-application route also lets the note carry its author, which the bulk path cannot:
     * it takes no actor, so every note it wrote was anonymous. On a screen whose purpose is to
     * evidence a hiring decision, an unattributed comment is close to worthless.
     *
     * <p>HIRING_MANAGER is admitted here deliberately, unlike on the bulk route. Commenting on a
     * candidate you are hiring is the hiring manager's core act; editing hundreds of records at
     * once is not.
     */
    @PostMapping("/{applicationId}/screening-notes")
    @PreAuthorize("hasAnyRole('ADMIN', 'HR_MANAGER', 'RECRUITER', 'HIRING_MANAGER')")
    public ResponseEntity<?> addScreeningNote(
            @PathVariable String applicationId,
            @RequestBody Map<String, Object> request,
            Authentication authentication) {
        String note = request.get("notes") == null ? null : request.get("notes").toString();

        if (note == null || note.trim().isEmpty()) {
            return ResponseEntity.badRequest().body(new ErrorResponse("A note cannot be empty"));
        }
        if (note.length() > 2000) {
            return ResponseEntity.badRequest()
                .body(new ErrorResponse("A note must not exceed 2000 characters"));
        }

        try {
            return ResponseEntity.ok(applicationManagementService.addScreeningNote(
                    applicationId, note.trim(), resolveAuthorName(authentication)));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(new ErrorResponse(e.getMessage()));
        }
    }

    /**
     * The note's author comes from the token, never the body — a client-supplied name would let a
     * caller attribute their opinion of a candidate to a colleague.
     */
    private String resolveAuthorName(Authentication authentication) {
        if (authentication == null) return "Unknown user";

        if (authentication.getPrincipal() instanceof Jwt jwt) {
            String email = jwt.getClaimAsString("email");
            if (email != null) {
                return userRepository.findByEmail(email)
                        .map(ApplicationManagementController::displayName)
                        .orElse(email);
            }
        } else if (authentication.getPrincipal() instanceof User user) {
            return displayName(user);
        }
        return authentication.getName() == null ? "Unknown user" : authentication.getName();
    }

    private static String displayName(User user) {
        String name = ((user.getFirstName() == null ? "" : user.getFirstName()) + " "
                + (user.getLastName() == null ? "" : user.getLastName())).trim();
        return name.isEmpty() ? user.getEmail() : name;
    }

    /**
     * Get application statistics
     * GET /api/applications/manage/statistics
     */
    @GetMapping("/statistics")
    @PreAuthorize("hasAnyRole('ADMIN', 'HR_MANAGER', 'RECRUITER', 'HIRING_MANAGER', 'HR_ADMINISTRATOR')")
    public ResponseEntity<?> getApplicationStatistics() {
        try {
            var stats = applicationManagementService.getApplicationStatistics();
            return ResponseEntity.ok(stats);
        } catch (Exception e) {
            return ResponseEntity.badRequest()
                .body(new ErrorResponse("Failed to get statistics: " + e.getMessage()));
        }
    }

    /**
     * Get applications requiring attention
     * GET /api/applications/manage/attention
     */
    @GetMapping("/attention")
    @PreAuthorize("hasAnyRole('ADMIN', 'HR_MANAGER', 'RECRUITER', 'HIRING_MANAGER', 'HR_ADMINISTRATOR')")
    public ResponseEntity<?> getApplicationsRequiringAttention(
            @RequestParam(defaultValue = "7") int daysThreshold) {
        try {
            var applications = applicationManagementService.getApplicationsRequiringAttention(daysThreshold);
            return ResponseEntity.ok(applications);
        } catch (Exception e) {
            return ResponseEntity.badRequest()
                .body(new ErrorResponse("Failed to get applications requiring attention: " + e.getMessage()));
        }
    }

    /**
     * Export applications data
     * GET /api/applications/manage/export
     */
    @GetMapping("/export")
    @PreAuthorize("hasAnyRole('ADMIN', 'HR_MANAGER')")
    public ResponseEntity<?> exportApplications(
            @RequestParam(required = false) List<String> applicationIds,
            @RequestParam(required = false) List<String> fields,
            @RequestParam(defaultValue = "json") String format) {
        try {
            // Ids are UUID strings here, as they are everywhere in this system. This parsed them to
            // Long first, which threw NumberFormatException on every real id and surfaced as
            // "Export failed" — so exporting a selection could never work, only exporting
            // everything. The service turned them straight back into strings anyway.
            var data = applicationManagementService.exportApplications(applicationIds, fields);

            Map<String, Object> response = new HashMap<>();
            response.put("format", format);
            response.put("recordCount", data.size());
            response.put("data", data);
            response.put("exportedAt", LocalDateTime.now());

            return ResponseEntity.ok(response);
        } catch (Exception e) {
            return ResponseEntity.badRequest()
                .body(new ErrorResponse("Export failed: " + e.getMessage()));
        }
    }

    /**
     * Get available filter options
     * GET /api/applications/manage/filter-options
     */
    @GetMapping("/filter-options")
    @PreAuthorize("hasAnyRole('ADMIN', 'HR_MANAGER', 'RECRUITER', 'HIRING_MANAGER', 'HR_ADMINISTRATOR')")
    public ResponseEntity<?> getFilterOptions() {
        try {
            return ResponseEntity.ok(applicationManagementService.getFilterOptions());
        } catch (Exception e) {
            return ResponseEntity.badRequest()
                .body(new ErrorResponse("Failed to get filter options: " + e.getMessage()));
        }
    }
}
