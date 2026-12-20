package com.arthmatic.shumelahire.controller;

import com.arthmatic.shumelahire.dto.ErrorResponse;
import com.arthmatic.shumelahire.dto.JobPostingCreateRequest;
import com.arthmatic.shumelahire.dto.JobPostingResponse;
import com.arthmatic.shumelahire.dto.JobPostingSummaryResponse;
import com.arthmatic.shumelahire.entity.EmploymentType;
import com.arthmatic.shumelahire.entity.ExperienceLevel;
import com.arthmatic.shumelahire.entity.JobPostingStatus;
import com.arthmatic.shumelahire.security.ActorResolver;
import com.arthmatic.shumelahire.service.JobPostingService;
import jakarta.validation.Valid;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/job-postings")
public class JobPostingController {

    private static final Logger logger = LoggerFactory.getLogger(JobPostingController.class);

    private final JobPostingService jobPostingService;
    private final ActorResolver actorResolver;

    @org.springframework.beans.factory.annotation.Autowired
    private com.arthmatic.shumelahire.service.RequisitionPublishingService requisitionPublishingService;

    public JobPostingController(JobPostingService jobPostingService, ActorResolver actorResolver) {
        this.jobPostingService = jobPostingService;
        this.actorResolver = actorResolver;
    }

    /**
     * The posting an approved requisition would produce, for the read-only review screen, plus any
     * postings already raised from it.
     * GET /api/job-postings/from-requisition/{requisitionId}/preview
     */
    @GetMapping("/from-requisition/{requisitionId}/preview")
    @PreAuthorize("hasAnyRole('ADMIN', 'HR_MANAGER', 'RECRUITER', 'HIRING_MANAGER')")
    public ResponseEntity<?> previewFromRequisition(@PathVariable String requisitionId) {
        try {
            return ResponseEntity.ok(requisitionPublishingService.preview(requisitionId));
        } catch (IllegalArgumentException | IllegalStateException e) {
            return ResponseEntity.badRequest().body(new ErrorResponse(e.getMessage()));
        }
    }

    /**
     * Create a posting from an approved requisition and publish it to the chosen channels.
     * POST /api/job-postings/from-requisition  {"requisitionId": "...", "boardTypes": ["INTERNAL_PORTAL", ...]}
     *
     * <p>The requisition's approval stands in for the posting's own, so the roles that raise
     * requisitions may publish here, unlike {@code /{id}/publish}. See
     * {@code JobPostingService.publishFromRequisition}.</p>
     */
    @PostMapping("/from-requisition")
    @PreAuthorize("hasAnyRole('ADMIN', 'HR_MANAGER', 'RECRUITER', 'HIRING_MANAGER')")
    public ResponseEntity<?> publishFromRequisition(org.springframework.security.core.Authentication authentication,
                                                    @RequestBody PublishFromRequisitionRequest request) {
        if (request == null || request.requisitionId() == null || request.requisitionId().isBlank()) {
            return ResponseEntity.badRequest().body(new ErrorResponse("Select a requisition."));
        }
        String actor = actorResolver.userId(authentication).orElse(null);
        try {
            List<com.arthmatic.shumelahire.entity.JobBoardType> boards = request.boardTypes() == null
                    ? List.of()
                    : request.boardTypes().stream().map(com.arthmatic.shumelahire.entity.JobBoardType::valueOf).toList();
            return ResponseEntity.status(HttpStatus.CREATED)
                    .body(requisitionPublishingService.publish(request.requisitionId(), boards, actor));
        } catch (IllegalArgumentException | IllegalStateException e) {
            logger.warn("Failed to publish from requisition {}: {}", request.requisitionId(), e.getMessage());
            return ResponseEntity.badRequest().body(new ErrorResponse(e.getMessage()));
        }
    }

    /** Body of {@link #publishFromRequisition}. */
    public record PublishFromRequisitionRequest(String requisitionId, List<String> boardTypes) {}

    /**
     * Create new job posting
     * POST /api/job-postings
     */
    @PostMapping
    @PreAuthorize("hasAnyRole('ADMIN', 'HR_MANAGER', 'RECRUITER', 'HIRING_MANAGER')")
    public ResponseEntity<?> createJobPosting(@Valid @RequestBody JobPostingCreateRequest request,
                                              @RequestParam String createdBy) {
        try {
            logger.info("Creating job posting: {} by user {}", request.getTitle(), createdBy);
            JobPostingResponse response = jobPostingService.createJobPosting(request, createdBy);
            return ResponseEntity.status(HttpStatus.CREATED).body(response);
        } catch (IllegalArgumentException e) {
            logger.warn("Failed to create job posting: {}", e.getMessage());
            return ResponseEntity.badRequest().body(new ErrorResponse(e.getMessage()));
        } catch (Exception e) {
            logger.error("Error creating job posting", e);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                    .body(new ErrorResponse("Internal server error"));
        }
    }

    /**
     * Update job posting
     * PUT /api/job-postings/{id}
     */
    @PutMapping("/{id}")
    @PreAuthorize("hasAnyRole('ADMIN', 'HR_MANAGER', 'RECRUITER', 'HIRING_MANAGER')")
    public ResponseEntity<?> updateJobPosting(@PathVariable String id,
                                              @Valid @RequestBody JobPostingCreateRequest request,
                                              @RequestParam String updatedBy) {
        try {
            logger.info("Updating job posting: {} by user {}", id, updatedBy);
            JobPostingResponse response = jobPostingService.updateJobPosting(id, request, updatedBy);
            return ResponseEntity.ok(response);
        } catch (IllegalArgumentException | IllegalStateException e) {
            logger.warn("Failed to update job posting {}: {}", id, e.getMessage());
            return ResponseEntity.badRequest().body(new ErrorResponse(e.getMessage()));
        } catch (Exception e) {
            logger.error("Error updating job posting {}", id, e);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                    .body(new ErrorResponse("Internal server error"));
        }
    }

    /**
     * Get job posting by ID
     * GET /api/job-postings/{id}
     */
    @GetMapping("/{id}")
    @PreAuthorize("hasAnyRole('ADMIN', 'HR_MANAGER', 'RECRUITER', 'HIRING_MANAGER')")
    public ResponseEntity<?> getJobPosting(@PathVariable String id) {
        try {
            JobPostingResponse response = jobPostingService.getJobPosting(id);
            return ResponseEntity.ok(response);
        } catch (IllegalArgumentException e) {
            logger.warn("Job posting not found: {}", id);
            return ResponseEntity.notFound().build();
        } catch (Exception e) {
            logger.error("Error getting job posting {}", id, e);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                    .body(new ErrorResponse("Internal server error"));
        }
    }

    /**
     * Get job posting by slug
     * GET /api/job-postings/slug/{slug}
     */
    @GetMapping("/slug/{slug}")
    @PreAuthorize("hasAnyRole('ADMIN', 'HR_MANAGER', 'RECRUITER', 'HIRING_MANAGER')")
    public ResponseEntity<?> getJobPostingBySlug(@PathVariable String slug) {
        try {
            JobPostingResponse response = jobPostingService.getJobPostingBySlug(slug);
            return ResponseEntity.ok(response);
        } catch (IllegalArgumentException e) {
            logger.warn("Job posting not found with slug: {}", slug);
            return ResponseEntity.notFound().build();
        } catch (Exception e) {
            logger.error("Error getting job posting by slug {}", slug, e);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                    .body(new ErrorResponse("Internal server error"));
        }
    }

    /**
     * Search job postings with pagination
     * GET /api/job-postings?search={term}&page={page}&size={size}&sort={field}
     */
    @GetMapping
    @PreAuthorize("hasAnyRole('ADMIN', 'HR_MANAGER', 'RECRUITER', 'HIRING_MANAGER')")
    public ResponseEntity<?> searchJobPostings(
            @RequestParam(required = false) String search,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size,
            @RequestParam(defaultValue = "createdAt") String sort,
            @RequestParam(defaultValue = "desc") String direction) {
        try {
            Sort.Direction sortDirection = Sort.Direction.fromString(direction);
            Pageable pageable = PageRequest.of(page, size, Sort.by(sortDirection, sort));

            Page<JobPostingResponse> results = jobPostingService.searchJobPostings(search, pageable);
            return ResponseEntity.ok(results);
        } catch (Exception e) {
            logger.error("Error searching job postings", e);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                    .body(new ErrorResponse("Internal server error"));
        }
    }

    /**
     * Advanced search with filters
     * GET /api/job-postings/search
     */
    @GetMapping("/search")
    @PreAuthorize("hasAnyRole('ADMIN', 'HR_MANAGER', 'RECRUITER', 'HIRING_MANAGER')")
    public ResponseEntity<?> searchJobPostingsWithFilters(
            @RequestParam(required = false) String search,
            @RequestParam(required = false) String department,
            @RequestParam(required = false) EmploymentType employmentType,
            @RequestParam(required = false) ExperienceLevel experienceLevel,
            @RequestParam(required = false) String location,
            @RequestParam(required = false) Boolean remoteWork,
            @RequestParam(required = false) JobPostingStatus status,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size,
            @RequestParam(defaultValue = "publishedAt") String sort,
            @RequestParam(defaultValue = "desc") String direction) {
        try {
            Sort.Direction sortDirection = Sort.Direction.fromString(direction);
            Pageable pageable = PageRequest.of(page, size, Sort.by(sortDirection, sort));

            Page<JobPostingResponse> results = jobPostingService.searchJobPostingsWithFilters(
                    search, department, employmentType, experienceLevel,
                    location, remoteWork, status, pageable);
            return ResponseEntity.ok(results);
        } catch (Exception e) {
            logger.error("Error searching job postings with filters", e);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                    .body(new ErrorResponse("Internal server error"));
        }
    }

    /**
     * Get published jobs for public viewing
     * GET /api/job-postings/published
     */
    @GetMapping("/published")
    @PreAuthorize("hasAnyRole('ADMIN', 'HR_MANAGER', 'RECRUITER', 'HIRING_MANAGER')")
    public ResponseEntity<?> getPublishedJobs(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size,
            @RequestParam(defaultValue = "publishedAt") String sort,
            @RequestParam(defaultValue = "desc") String direction) {
        try {
            Sort.Direction sortDirection = Sort.Direction.fromString(direction);
            Pageable pageable = PageRequest.of(page, size, Sort.by(sortDirection, sort));

            Page<JobPostingResponse> results = jobPostingService.getPublishedJobs(pageable);
            return ResponseEntity.ok(results);
        } catch (Exception e) {
            logger.error("Error getting published jobs", e);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                    .body(new ErrorResponse("Internal server error"));
        }
    }

    /**
     * Every job posting linked to a requisition the calling Hiring Manager is assigned to —
     * additive alongside {@link #getPublishedJobs}, which stays tenant-wide for every role.
     * GET /api/job-postings/mine
     */
    @GetMapping("/mine")
    @PreAuthorize("hasAnyRole('HIRING_MANAGER', 'ADMIN')")
    public ResponseEntity<?> getMyJobPostings(Authentication authentication) {
        String hiringManagerId = actorResolver.userId(authentication).orElse(null);
        if (hiringManagerId == null) {
            return ResponseEntity.ok(List.of());
        }
        return ResponseEntity.ok(jobPostingService.getMyJobPostings(hiringManagerId));
    }

    /**
     * Get job postings by status
     * GET /api/job-postings/status/{status}
     */
    @GetMapping("/status/{status}")
    @PreAuthorize("hasAnyRole('ADMIN', 'HR_MANAGER', 'RECRUITER')")
    public ResponseEntity<?> getJobPostingsByStatus(@PathVariable JobPostingStatus status) {
        try {
            List<JobPostingResponse> results = jobPostingService.getJobPostingsByStatus(status);
            return ResponseEntity.ok(results);
        } catch (Exception e) {
            logger.error("Error getting job postings by status {}", status, e);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                    .body(new ErrorResponse("Internal server error"));
        }
    }

    /**
     * Get job postings by creator
     * GET /api/job-postings/creator/{createdBy}
     */
    @GetMapping("/creator/{createdBy}")
    @PreAuthorize("hasAnyRole('ADMIN', 'HR_MANAGER', 'RECRUITER', 'HIRING_MANAGER')")
    public ResponseEntity<?> getJobPostingsByCreator(
            @PathVariable String createdBy,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size,
            @RequestParam(defaultValue = "createdAt") String sort,
            @RequestParam(defaultValue = "desc") String direction) {
        try {
            Sort.Direction sortDirection = Sort.Direction.fromString(direction);
            Pageable pageable = PageRequest.of(page, size, Sort.by(sortDirection, sort));

            Page<JobPostingResponse> results = jobPostingService.getJobPostingsByCreator(createdBy, pageable);
            return ResponseEntity.ok(results);
        } catch (Exception e) {
            logger.error("Error getting job postings by creator {}", createdBy, e);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                    .body(new ErrorResponse("Internal server error"));
        }
    }

    /**
     * Submit job posting for approval
     * POST /api/job-postings/{id}/submit-for-approval
     */
    @PostMapping("/{id}/submit-for-approval")
    @PreAuthorize("hasAnyRole('ADMIN', 'HR_MANAGER', 'RECRUITER', 'HIRING_MANAGER')")
    public ResponseEntity<?> submitForApproval(@PathVariable String id,
                                               @RequestParam String submittedBy) {
        try {
            JobPostingResponse response = jobPostingService.submitForApproval(id, submittedBy);
            return ResponseEntity.ok(response);
        } catch (IllegalArgumentException | IllegalStateException e) {
            logger.warn("Failed to submit job posting {} for approval: {}", id, e.getMessage());
            return ResponseEntity.badRequest().body(new ErrorResponse(e.getMessage()));
        } catch (Exception e) {
            logger.error("Error submitting job posting {} for approval", id, e);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                    .body(new ErrorResponse("Internal server error"));
        }
    }

    /**
     * Approve job posting
     * POST /api/job-postings/{id}/approve
     */
    @PostMapping("/{id}/approve")
    @PreAuthorize("hasAnyRole('ADMIN', 'HR_MANAGER')")
    public ResponseEntity<?> approveJobPosting(@PathVariable String id,
                                               @RequestParam String approvedBy,
                                               @RequestParam(required = false) String approvalNotes) {
        try {
            JobPostingResponse response = jobPostingService.approveJobPosting(id, approvedBy, approvalNotes);
            return ResponseEntity.ok(response);
        } catch (IllegalArgumentException | IllegalStateException e) {
            logger.warn("Failed to approve job posting {}: {}", id, e.getMessage());
            return ResponseEntity.badRequest().body(new ErrorResponse(e.getMessage()));
        } catch (Exception e) {
            logger.error("Error approving job posting {}", id, e);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                    .body(new ErrorResponse("Internal server error"));
        }
    }

    /**
     * Reject job posting
     * POST /api/job-postings/{id}/reject
     */
    @PostMapping("/{id}/reject")
    @PreAuthorize("hasAnyRole('ADMIN', 'HR_MANAGER')")
    public ResponseEntity<?> rejectJobPosting(@PathVariable String id,
                                              @RequestParam String rejectedBy,
                                              @RequestParam String rejectionReason) {
        try {
            JobPostingResponse response = jobPostingService.rejectJobPosting(id, rejectedBy, rejectionReason);
            return ResponseEntity.ok(response);
        } catch (IllegalArgumentException | IllegalStateException e) {
            logger.warn("Failed to reject job posting {}: {}", id, e.getMessage());
            return ResponseEntity.badRequest().body(new ErrorResponse(e.getMessage()));
        } catch (Exception e) {
            logger.error("Error rejecting job posting {}", id, e);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                    .body(new ErrorResponse("Internal server error"));
        }
    }

    /**
     * Publish job posting
     * POST /api/job-postings/{id}/publish
     */
    @PostMapping("/{id}/publish")
    // A Talent Acquisition Manager owns advertising for the vacancies they run, so HIRING_MANAGER
    // may publish. Note this does not weaken the approval controls: publishing still requires the
    // posting to be APPROVED (JobPosting.canBePublished), approval remains ADMIN/HR_MANAGER only,
    // and a requisition-linked posting still needs that requisition APPROVED.
    @PreAuthorize("hasAnyRole('ADMIN', 'HR_MANAGER', 'HIRING_MANAGER')")
    public ResponseEntity<?> publishJobPosting(@PathVariable String id,
                                               @RequestParam String publishedBy,
                                               @RequestParam(required = false) Boolean channelInternal,
                                               @RequestParam(required = false) Boolean channelExternal) {
        try {
            JobPostingResponse response = jobPostingService.publishJobPosting(id, publishedBy, channelInternal, channelExternal);
            return ResponseEntity.ok(response);
        } catch (IllegalArgumentException | IllegalStateException e) {
            logger.warn("Failed to publish job posting {}: {}", id, e.getMessage());
            return ResponseEntity.badRequest().body(new ErrorResponse(e.getMessage()));
        } catch (Exception e) {
            logger.error("Error publishing job posting {}", id, e);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                    .body(new ErrorResponse("Internal server error"));
        }
    }

    /**
     * Unpublish job posting
     * POST /api/job-postings/{id}/unpublish
     */
    @PostMapping("/{id}/unpublish")
    // Paired with publish above — whoever may advertise a vacancy may also withdraw it.
    @PreAuthorize("hasAnyRole('ADMIN', 'HR_MANAGER', 'HIRING_MANAGER')")
    public ResponseEntity<?> unpublishJobPosting(@PathVariable String id,
                                                 @RequestParam String unpublishedBy) {
        try {
            JobPostingResponse response = jobPostingService.unpublishJobPosting(id, unpublishedBy);
            return ResponseEntity.ok(response);
        } catch (IllegalArgumentException | IllegalStateException e) {
            logger.warn("Failed to unpublish job posting {}: {}", id, e.getMessage());
            return ResponseEntity.badRequest().body(new ErrorResponse(e.getMessage()));
        } catch (Exception e) {
            logger.error("Error unpublishing job posting {}", id, e);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                    .body(new ErrorResponse("Internal server error"));
        }
    }

    /**
     * Close job posting
     * POST /api/job-postings/{id}/close
     */
    @PostMapping("/{id}/close")
    @PreAuthorize("hasAnyRole('ADMIN', 'HR_MANAGER')")
    public ResponseEntity<?> closeJobPosting(@PathVariable String id,
                                             @RequestParam String closedBy) {
        try {
            JobPostingResponse response = jobPostingService.closeJobPosting(id, closedBy);
            return ResponseEntity.ok(response);
        } catch (IllegalArgumentException | IllegalStateException e) {
            logger.warn("Failed to close job posting {}: {}", id, e.getMessage());
            return ResponseEntity.badRequest().body(new ErrorResponse(e.getMessage()));
        } catch (Exception e) {
            logger.error("Error closing job posting {}", id, e);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                    .body(new ErrorResponse("Internal server error"));
        }
    }

    /**
     * Delete job posting
     * DELETE /api/job-postings/{id}
     */
    @DeleteMapping("/{id}")
    @PreAuthorize("hasAnyRole('ADMIN', 'HR_MANAGER')")
    public ResponseEntity<?> deleteJobPosting(@PathVariable String id,
                                              @RequestParam String deletedBy) {
        try {
            jobPostingService.deleteJobPosting(id, deletedBy);
            return ResponseEntity.noContent().build();
        } catch (IllegalArgumentException | IllegalStateException e) {
            logger.warn("Failed to delete job posting {}: {}", id, e.getMessage());
            return ResponseEntity.badRequest().body(new ErrorResponse(e.getMessage()));
        } catch (Exception e) {
            logger.error("Error deleting job posting {}", id, e);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                    .body(new ErrorResponse("Internal server error"));
        }
    }

    /**
     * Get jobs requiring approval
     * GET /api/job-postings/requiring-approval
     */
    @GetMapping("/requiring-approval")
    @PreAuthorize("hasAnyRole('ADMIN', 'HR_MANAGER')")
    public ResponseEntity<?> getJobsRequiringApproval() {
        try {
            List<JobPostingResponse> results = jobPostingService.getJobsRequiringApproval();
            return ResponseEntity.ok(results);
        } catch (Exception e) {
            logger.error("Error getting jobs requiring approval", e);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                    .body(new ErrorResponse("Internal server error"));
        }
    }

    /**
     * Get featured jobs
     * GET /api/job-postings/featured
     */
    @GetMapping("/featured")
    @PreAuthorize("hasAnyRole('ADMIN', 'HR_MANAGER', 'RECRUITER')")
    public ResponseEntity<?> getFeaturedJobs() {
        try {
            List<JobPostingResponse> results = jobPostingService.getFeaturedJobs();
            return ResponseEntity.ok(results);
        } catch (Exception e) {
            logger.error("Error getting featured jobs", e);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                    .body(new ErrorResponse("Internal server error"));
        }
    }

    /**
     * Get urgent jobs
     * GET /api/job-postings/urgent
     */
    @GetMapping("/urgent")
    @PreAuthorize("hasAnyRole('ADMIN', 'HR_MANAGER', 'RECRUITER')")
    public ResponseEntity<?> getUrgentJobs() {
        try {
            List<JobPostingResponse> results = jobPostingService.getUrgentJobs();
            return ResponseEntity.ok(results);
        } catch (Exception e) {
            logger.error("Error getting urgent jobs", e);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                    .body(new ErrorResponse("Internal server error"));
        }
    }

    /**
     * Get job posting statistics
     * GET /api/job-postings/statistics
     */
    /**
     * Counts for the whole advert set.
     * GET /api/job-postings/summary
     */
    @GetMapping("/summary")
    public ResponseEntity<JobPostingSummaryResponse> summary() {
        return ResponseEntity.ok(jobPostingService.summary());
    }

    @GetMapping("/statistics")
    @PreAuthorize("hasAnyRole('ADMIN', 'HR_MANAGER')")
    public ResponseEntity<?> getJobPostingStatistics() {
        try {
            List<Object[]> statistics = jobPostingService.getJobPostingStatistics();
            return ResponseEntity.ok(statistics);
        } catch (Exception e) {
            logger.error("Error getting job posting statistics", e);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                    .body(new ErrorResponse("Internal server error"));
        }
    }
}
