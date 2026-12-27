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
     * Who is acting: the signed-in user. The id the client sends is used only when the sign-in
     * matches no user record, and such a caller can never approve or reject.
     */
    private String actor(Authentication authentication, String claimed) {
        return actorResolver.userId(authentication).orElse(claimed);
    }

    /**
     * Approve and Reject are offered only to someone who may use them: an HR Manager or
     * Administrator who did not raise the posting. The entity knows only that it is pending.
     */
    private JobPostingResponse forViewer(JobPostingResponse posting, Authentication authentication) {
        return forViewer(List.of(posting), authentication).get(0);
    }

    private List<JobPostingResponse> forViewer(List<JobPostingResponse> postings, Authentication authentication) {
        boolean decides = authentication != null && authentication.getAuthorities().stream()
                .map(org.springframework.security.core.GrantedAuthority::getAuthority)
                .anyMatch(role -> role.equals("ROLE_ADMIN") || role.equals("ROLE_HR_MANAGER"));
        String viewerId = actorResolver.userId(authentication).orElse(null);
        for (JobPostingResponse posting : postings) {
            boolean mayDecide = decides && viewerId != null
                    && !viewerId.equals(posting.getCreatedBy()) && !viewerId.equals(posting.getSubmittedBy());
            posting.setCanBeApproved(posting.isCanBeApproved() && mayDecide);
            posting.setCanBeRejected(posting.isCanBeRejected() && mayDecide);
        }
        return postings;
    }

    private Page<JobPostingResponse> forViewer(Page<JobPostingResponse> postings, Authentication authentication) {
        forViewer(postings.getContent(), authentication);
        return postings;
    }

    /**
     * The posting an approved requisition would produce, for the read-only review screen, plus any
     * postings already raised from it.
     * GET /api/job-postings/from-requisition/{requisitionId}/preview
     */
    @GetMapping("/from-requisition/{requisitionId}/preview")
    @PreAuthorize("hasAnyRole('ADMIN', 'HR_MANAGER', 'RECRUITER', 'HIRING_MANAGER', 'HR_ADMINISTRATOR')")
    public ResponseEntity<?> previewFromRequisition(@PathVariable String requisitionId) {
        try {
            return ResponseEntity.ok(requisitionPublishingService.preview(requisitionId));
        } catch (IllegalArgumentException | IllegalStateException e) {
            return ResponseEntity.badRequest().body(new ErrorResponse(e.getMessage()));
        }
    }

    /**
     * Create a posting from an approved requisition and submit it for approval.
     * POST /api/job-postings/from-requisition  {"requisitionId": "...", "boardTypes": ["INTERNAL_PORTAL", ...]}
     *
     * <p>Approving it publishes it to the chosen channels; see
     * {@code RequisitionPublishingService.approve}.</p>
     */
    @PostMapping("/from-requisition")
    @PreAuthorize("hasAnyRole('ADMIN', 'HR_MANAGER', 'RECRUITER', 'HIRING_MANAGER', 'HR_ADMINISTRATOR')")
    public ResponseEntity<?> submitFromRequisition(org.springframework.security.core.Authentication authentication,
                                                    @RequestBody FromRequisitionRequest request) {
        if (request == null || request.requisitionId() == null || request.requisitionId().isBlank()) {
            return ResponseEntity.badRequest().body(new ErrorResponse("Select a requisition."));
        }
        String actor = actorResolver.userId(authentication).orElse(null);
        try {
            List<com.arthmatic.shumelahire.entity.JobBoardType> boards = request.boardTypes() == null
                    ? List.of()
                    : request.boardTypes().stream().map(com.arthmatic.shumelahire.entity.JobBoardType::valueOf).toList();
            return ResponseEntity.status(HttpStatus.CREATED)
                    .body(requisitionPublishingService.submit(request.requisitionId(), boards, actor));
        } catch (IllegalArgumentException | IllegalStateException e) {
            logger.warn("Failed to raise a posting from requisition {}: {}", request.requisitionId(), e.getMessage());
            return ResponseEntity.badRequest().body(new ErrorResponse(e.getMessage()));
        }
    }

    /** Body of {@link #submitFromRequisition}. */
    public record FromRequisitionRequest(String requisitionId, List<String> boardTypes) {}

    /**
     * Create new job posting
     * POST /api/job-postings
     */
    @PostMapping
    @PreAuthorize("hasAnyRole('ADMIN', 'HR_MANAGER', 'RECRUITER', 'HIRING_MANAGER', 'HR_ADMINISTRATOR')")
    public ResponseEntity<?> createJobPosting(@Valid @RequestBody JobPostingCreateRequest request,
                                              @RequestParam(required = false) String createdBy,
                                               Authentication authentication) {
        createdBy = actor(authentication, createdBy);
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
    @PreAuthorize("hasAnyRole('ADMIN', 'HR_MANAGER', 'RECRUITER', 'HIRING_MANAGER', 'HR_ADMINISTRATOR')")
    public ResponseEntity<?> updateJobPosting(@PathVariable String id,
                                              @Valid @RequestBody JobPostingCreateRequest request,
                                              @RequestParam(required = false) String updatedBy,
                                               Authentication authentication) {
        updatedBy = actor(authentication, updatedBy);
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
    @PreAuthorize("hasAnyRole('ADMIN', 'HR_MANAGER', 'RECRUITER', 'HIRING_MANAGER', 'HR_ADMINISTRATOR')")
    public ResponseEntity<?> getJobPosting(@PathVariable String id, Authentication authentication) {
        try {
            JobPostingResponse response = jobPostingService.getJobPosting(id);
            return ResponseEntity.ok(forViewer(response, authentication));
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
    @PreAuthorize("hasAnyRole('ADMIN', 'HR_MANAGER', 'RECRUITER', 'HIRING_MANAGER', 'HR_ADMINISTRATOR')")
    public ResponseEntity<?> getJobPostingBySlug(@PathVariable String slug, Authentication authentication) {
        try {
            JobPostingResponse response = jobPostingService.getJobPostingBySlug(slug);
            return ResponseEntity.ok(forViewer(response, authentication));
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
    @PreAuthorize("hasAnyRole('ADMIN', 'HR_MANAGER', 'RECRUITER', 'HIRING_MANAGER', 'HR_ADMINISTRATOR')")
    public ResponseEntity<?> searchJobPostings(
            @RequestParam(required = false) String search,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size,
            @RequestParam(defaultValue = "createdAt") String sort,
            @RequestParam(defaultValue = "desc") String direction,
            Authentication authentication) {
        try {
            Sort.Direction sortDirection = Sort.Direction.fromString(direction);
            Pageable pageable = PageRequest.of(page, size, Sort.by(sortDirection, sort));

            Page<JobPostingResponse> results = jobPostingService.searchJobPostings(search, pageable);
            return ResponseEntity.ok(forViewer(results, authentication));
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
    @PreAuthorize("hasAnyRole('ADMIN', 'HR_MANAGER', 'RECRUITER', 'HIRING_MANAGER', 'HR_ADMINISTRATOR')")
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
            @RequestParam(defaultValue = "desc") String direction,
            @RequestParam(defaultValue = "false") boolean mine,
            @RequestParam(defaultValue = "false") boolean closingSoon,
            Authentication authentication) {
        // Outside the try: a refusal must stay a 403, not become a 500.
        String ownerId = actorResolver.ownerFilter(mine, authentication);
        try {
            Sort.Direction sortDirection = Sort.Direction.fromString(direction);
            Pageable pageable = PageRequest.of(page, size, Sort.by(sortDirection, sort));

            Page<JobPostingResponse> results = jobPostingService.searchJobPostingsWithFilters(
                    search, department, employmentType, experienceLevel,
                    location, remoteWork, status, pageable, ownerId, closingSoon);
            return ResponseEntity.ok(forViewer(results, authentication));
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
    @PreAuthorize("hasAnyRole('ADMIN', 'HR_MANAGER', 'RECRUITER', 'HIRING_MANAGER', 'HR_ADMINISTRATOR')")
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
        return ResponseEntity.ok(forViewer(jobPostingService.getMyJobPostings(hiringManagerId), authentication));
    }

    /**
     * Get job postings by status
     * GET /api/job-postings/status/{status}
     */
    @GetMapping("/status/{status}")
    @PreAuthorize("hasAnyRole('ADMIN', 'HR_MANAGER', 'RECRUITER', 'HR_ADMINISTRATOR')")
    public ResponseEntity<?> getJobPostingsByStatus(@PathVariable JobPostingStatus status,
                                                    Authentication authentication) {
        try {
            List<JobPostingResponse> results = jobPostingService.getJobPostingsByStatus(status);
            return ResponseEntity.ok(forViewer(results, authentication));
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
    @PreAuthorize("hasAnyRole('ADMIN', 'HR_MANAGER', 'RECRUITER', 'HIRING_MANAGER', 'HR_ADMINISTRATOR')")
    public ResponseEntity<?> getJobPostingsByCreator(
            @PathVariable String createdBy,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size,
            @RequestParam(defaultValue = "createdAt") String sort,
            @RequestParam(defaultValue = "desc") String direction,
            Authentication authentication) {
        try {
            Sort.Direction sortDirection = Sort.Direction.fromString(direction);
            Pageable pageable = PageRequest.of(page, size, Sort.by(sortDirection, sort));

            Page<JobPostingResponse> results = jobPostingService.getJobPostingsByCreator(createdBy, pageable);
            return ResponseEntity.ok(forViewer(results, authentication));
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
    @PreAuthorize("hasAnyRole('ADMIN', 'HR_MANAGER', 'RECRUITER', 'HIRING_MANAGER', 'HR_ADMINISTRATOR')")
    public ResponseEntity<?> submitForApproval(@PathVariable String id,
                                               @RequestParam(required = false) String submittedBy,
                                               Authentication authentication) {
        submittedBy = actor(authentication, submittedBy);
        try {
            JobPostingResponse response = jobPostingService.submitForApproval(id, submittedBy);
            return ResponseEntity.ok(forViewer(response, authentication));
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
                                               @RequestParam(required = false) String approvalNotes,
                                               Authentication authentication) {
        // The approver is whoever is signed in. An id sent by the client is not read: it would let
        // the person who raised a posting approve it under somebody else's name.
        String approvedBy = actorResolver.userId(authentication).orElse(null);
        try {
            JobPostingResponse response = requisitionPublishingService.approve(
                    id, approvedBy, actorResolver.userName(authentication), approvalNotes);
            return ResponseEntity.ok(forViewer(response, authentication));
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
                                              @RequestParam String rejectionReason,
                                              Authentication authentication) {
        String rejectedBy = actorResolver.userId(authentication).orElse(null);
        try {
            JobPostingResponse response = jobPostingService.rejectJobPosting(id, rejectedBy, rejectionReason);
            return ResponseEntity.ok(forViewer(response, authentication));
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
                                               @RequestParam(required = false) String publishedBy,
                                               @RequestParam(required = false) Boolean channelInternal,
                                               @RequestParam(required = false) Boolean channelExternal,
                                               Authentication authentication) {
        publishedBy = actor(authentication, publishedBy);
        try {
            JobPostingResponse response = requisitionPublishingService.publish(id, publishedBy, channelInternal, channelExternal);
            return ResponseEntity.ok(forViewer(response, authentication));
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
                                                 @RequestParam(required = false) String unpublishedBy,
                                               Authentication authentication) {
        unpublishedBy = actor(authentication, unpublishedBy);
        try {
            JobPostingResponse response = jobPostingService.unpublishJobPosting(id, unpublishedBy);
            return ResponseEntity.ok(forViewer(response, authentication));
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
                                             @RequestParam(required = false) String closedBy,
                                             // Register #126: closing ends every live candidacy
                                             // under the posting, and had no reason parameter at
                                             // all. Required by the service, not by Spring, so the
                                             // refusal arrives as a readable 400 rather than a
                                             // binding error.
                                             @RequestParam(required = false) String closureReason,
                                               Authentication authentication) {
        closedBy = actor(authentication, closedBy);
        try {
            JobPostingResponse response = jobPostingService.closeJobPosting(id, closedBy, closureReason);
            return ResponseEntity.ok(forViewer(response, authentication));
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
                                              @RequestParam(required = false) String deletedBy,
                                              Authentication authentication) {
        try {
            // Register #126: this was `@RequestParam String deletedBy` — required — while both
            // callers on the job-postings page send `deletedBy` in a JSON body with no query
            // string, so every delete was rejected at binding with
            // `Required request parameter 'deletedBy' ... is not present` and the service was never
            // reached. Reproduced in JobPostingDeleteBindingTest before being called a bug.
            //
            // Fixed here rather than at the two call sites: a body on a DELETE is ill-defined and
            // intermediaries drop it, and a client-asserted actor identity should not be trusted
            // anyway. Same `actor(...)` helper every other mutation in this controller uses — the
            // principal wins, with any supplied value as the fallback.
            jobPostingService.deleteJobPosting(id, actor(authentication, deletedBy));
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
    @PreAuthorize("hasAnyRole('ADMIN', 'HR_MANAGER', 'RECRUITER', 'HR_ADMINISTRATOR')")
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
    @PreAuthorize("hasAnyRole('ADMIN', 'HR_MANAGER', 'RECRUITER', 'HR_ADMINISTRATOR')")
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
    public ResponseEntity<JobPostingSummaryResponse> summary(
            @RequestParam(defaultValue = "false") boolean mine, Authentication authentication) {
        return ResponseEntity.ok(jobPostingService.summary(actorResolver.ownerFilter(mine, authentication)));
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
