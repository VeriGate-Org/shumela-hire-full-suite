package com.arthmatic.shumelahire.controller;

import com.arthmatic.shumelahire.dto.ApplicationSummaryResponse;
import com.arthmatic.shumelahire.dto.ApplicationCreateRequest;
import com.arthmatic.shumelahire.dto.ApplicationResponse;
import com.arthmatic.shumelahire.dto.ApplicationWithdrawRequest;
import com.arthmatic.shumelahire.dto.CanApplyResponse;
import com.arthmatic.shumelahire.dto.DocumentResponse;
import com.arthmatic.shumelahire.dto.ErrorResponse;
import com.arthmatic.shumelahire.entity.Applicant;
import com.arthmatic.shumelahire.entity.ApplicationStatus;
import com.arthmatic.shumelahire.entity.User;
import com.arthmatic.shumelahire.repository.ApplicantDataRepository;
import com.arthmatic.shumelahire.repository.DocumentDataRepository;
import com.arthmatic.shumelahire.service.ApplicantService;
import com.arthmatic.shumelahire.service.ApplicationDocumentService;
import com.arthmatic.shumelahire.service.ApplicationService;
import jakarta.validation.Valid;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import com.arthmatic.shumelahire.security.ActorResolver;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;

@RestController
@RequestMapping("/api/applications")
public class ApplicationController {

    private static final Logger logger = LoggerFactory.getLogger(ApplicationController.class);

    private final ApplicationService applicationService;
    private final DocumentDataRepository documentRepository;
    private final ApplicantDataRepository applicantRepository;
    private final ApplicantService applicantService;
    private final ActorResolver actorResolver;
    private final ApplicationDocumentService applicationDocumentService;

    public ApplicationController(ApplicationService applicationService,
                                 DocumentDataRepository documentRepository,
                                 ApplicantDataRepository applicantRepository,
                                 ApplicantService applicantService,
                                 ActorResolver actorResolver,
                                 ApplicationDocumentService applicationDocumentService) {
        this.applicationService = applicationService;
        this.documentRepository = documentRepository;
        this.applicantRepository = applicantRepository;
        this.actorResolver = actorResolver;
        this.applicantService = applicantService;
        this.applicationDocumentService = applicationDocumentService;
    }

    /**
     * The applicant an application should be filed against.
     *
     * <p>A candidate applying for themselves never supplies this: the public form posts only the
     * job, so {@code applicantId} arrived null and bean validation rejected the request before the
     * controller ran — the whole public application journey ended in a 400 with an empty body.</p>
     *
     * <p>It is resolved from the authenticated principal rather than the payload, because a
     * client-supplied applicant id on an endpoint an applicant can reach is an authorisation hole:
     * it would let any signed-in candidate file an application in somebody else's name. Staff roles
     * still capture applications on a candidate's behalf — agency submissions, paper forms — by
     * naming the applicant explicitly.</p>
     *
     * <p>Register #140: a real company employee can hold any staff role (Admin, HR Manager,
     * Recruiter, Hiring Manager, Interviewer, Executive), not just the generic {@code EMPLOYEE}
     * tier — and the internal-mobility self-apply page never supplies {@code applicantId}
     * regardless of which role the applying employee holds. Treating every non-{@code APPLICANT}/
     * {@code EMPLOYEE} role as "must name someone else" rejected every one of them with "Applicant
     * ID is required". An absent id now always resolves the caller's own applicant record, the same
     * way Applicant/Employee self-service already did; an explicit id is still honoured as filing on
     * somebody else's behalf. Nothing here widens who may *impersonate* another applicant — that
     * stays refused for Applicant and Employee exactly as before.</p>
     *
     * <p>Interviewer is grouped with Applicant/Employee, not with the rest of staff: an interviewer
     * keeps the read-only boundary pinned by {@code InterviewerRecordAccessTest} everywhere else, so
     * self-apply must not become a side door for filing on someone else's behalf — they get the
     * same self-service reach as an Applicant or Employee, never a staff-style named submission.</p>
     */
    private String resolveApplicantForSubmission(ApplicationCreateRequest request,
                                                 Authentication authentication) {
        if (isApplicant(authentication) || isEmployee(authentication) || isInterviewer(authentication)) {
            String ownId = resolveApplicantId(authentication);
            String supplied = request.getApplicantId();
            if (supplied != null && !supplied.equals(ownId)) {
                throw new AccessDeniedException("Applicants may only apply on their own behalf");
            }
            return ownId;
        }

        // Any other staff role: an explicit id is filing on a candidate's behalf, unchanged. No id
        // is that staff member applying for themselves — internal mobility, same as Employee.
        String supplied = request.getApplicantId();
        if (supplied != null) {
            return supplied;
        }
        return resolveApplicantId(authentication);
    }

    private String resolveApplicantId(Authentication authentication) {
        String email = extractAuthenticatedEmail(authentication);
        if (email == null) {
            throw new AccessDeniedException("Applicant email missing from authentication");
        }
        if (isApplicant(authentication)) {
            return applicantRepository.findByEmail(email)
                    .map(Applicant::getId)
                    .orElseThrow(() -> new AccessDeniedException("Applicant profile not found for authenticated user"));
        }
        // Every staff role auto-provisions an applicant profile on first self-apply, the same way
        // Employee already did — resolveOrCreateApplicantIdForEmployee is role-agnostic by
        // construction, it only ever resolves or creates against an email.
        return applicantService.resolveOrCreateApplicantIdForEmployee(email);
    }

    private String extractAuthenticatedEmail(Authentication authentication) {
        if (authentication == null) return null;
        if (authentication.getPrincipal() instanceof Jwt jwt) {
            return jwt.getClaimAsString("email");
        }
        if (authentication.getPrincipal() instanceof User user) {
            return user.getEmail();
        }
        return null;
    }

    private boolean isApplicant(Authentication authentication) {
        if (authentication == null) return false;
        for (GrantedAuthority authority : authentication.getAuthorities()) {
            if ("ROLE_APPLICANT".equals(authority.getAuthority())) {
                return true;
            }
        }
        return false;
    }

    // Employees get the same self-service application flow as Applicants
    // (browse jobs, apply, track their own applications) — see
    // ApplicantService.resolveOrCreateApplicantIdForEmployee for how their
    // Applicant record gets created on first use.
    private boolean isEmployee(Authentication authentication) {
        if (authentication == null) return false;
        for (GrantedAuthority authority : authentication.getAuthorities()) {
            if ("ROLE_EMPLOYEE".equals(authority.getAuthority())) {
                return true;
            }
        }
        return false;
    }

    private boolean isInterviewer(Authentication authentication) {
        if (authentication == null) return false;
        for (GrantedAuthority authority : authentication.getAuthorities()) {
            if ("ROLE_INTERVIEWER".equals(authority.getAuthority())) {
                return true;
            }
        }
        return false;
    }

    /**
     * Submit new application
     * POST /api/applications
     */
    @PostMapping
    @PreAuthorize("hasAnyRole('ADMIN', 'HR_MANAGER', 'RECRUITER', 'HIRING_MANAGER', 'INTERVIEWER', 'EXECUTIVE', 'HR_ADMINISTRATOR', 'APPLICANT', 'EMPLOYEE')")
    public ResponseEntity<?> submitApplication(@Valid @RequestBody ApplicationCreateRequest request,
                                               Authentication authentication) {
        try {
            request.setApplicantId(resolveApplicantForSubmission(request, authentication));
            logger.info("Submitting application for applicant {} to job {}",
                       request.getApplicantId(), request.getJobAdId());
            ApplicationResponse response = applicationService.submitApplication(request);
            return ResponseEntity.status(HttpStatus.CREATED).body(response);
        } catch (AccessDeniedException e) {
            logger.warn("Rejected application submission: {}", e.getMessage());
            return ResponseEntity.status(HttpStatus.FORBIDDEN).body(new ErrorResponse(e.getMessage()));
        } catch (IllegalArgumentException e) {
            logger.warn("Failed to submit application: {}", e.getMessage());
            return ResponseEntity.badRequest().body(new ErrorResponse(e.getMessage()));
        } catch (Exception e) {
            logger.error("Error submitting application", e);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                    .body(new ErrorResponse("Internal server error"));
        }
    }

    /**
     * Get application by ID
     * GET /api/applications/{id}
     */
    /**
     * One application record.
     *
     * <p>INTERVIEWER is admitted here and on no write route. A hiring manager sends a panel member
     * the candidate's link before an interview, and until now that link answered 403 — which makes
     * the record's whole reason for having an address useless.
     *
     * <p>What an interviewer sees is bounded by the other controllers rather than by this one:
     * offers, verification results and pipeline transitions each exclude the role, so the link
     * opens the candidate and the vacancy without opening their salary or their criminal record
     * check. That split is deliberate — "may open the record" is not "may see everything on it".
     */
    @GetMapping("/{id}")
    @PreAuthorize("hasAnyRole('ADMIN', 'HR_MANAGER', 'RECRUITER', 'HIRING_MANAGER', 'INTERVIEWER', 'HR_ADMINISTRATOR')")
    public ResponseEntity<?> getApplication(@PathVariable String id, Authentication authentication) {
        try {
            ApplicationResponse response = applicationService.getApplication(id);
            // After, not instead of, building the response — register #53. recordView's own
            // internals already swallow every failure; this second try/catch is defence in depth
            // for the one guarantee this addition must never break — a view-recording problem can
            // never turn a successful read into a 500 — rather than resting that guarantee on a
            // single layer.
            try {
                applicationService.recordView(id, actorResolver.userId(authentication).orElse(null),
                        actorResolver.userName(authentication));
            } catch (Exception viewTrackingFailure) {
                logger.warn("Could not record view for application {}", id, viewTrackingFailure);
            }
            return ResponseEntity.ok(response);
        } catch (IllegalArgumentException e) {
            logger.warn("Application not found: {}", id);
            return ResponseEntity.notFound().build();
        } catch (Exception e) {
            logger.error("Error getting application {}", id, e);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                    .body(new ErrorResponse("Internal server error"));
        }
    }

    /**
     * Search applications with pagination
     * GET /api/applications?search={term}&status={status}&department={department}&page={page}&size={size}&sort={field}
     */
    @GetMapping
    @PreAuthorize("hasAnyRole('ADMIN', 'HR_MANAGER', 'RECRUITER', 'HIRING_MANAGER', 'HR_ADMINISTRATOR')")
    public ResponseEntity<?> searchApplications(
            @RequestParam(required = false) String search,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String department,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size,
            @RequestParam(defaultValue = "submittedAt") String sort,
            @RequestParam(defaultValue = "desc") String direction,
            @RequestParam(defaultValue = "false") boolean mine,
            Authentication authentication) {
        String ownerId = actorResolver.ownerFilter(mine, authentication);
        try {
            Sort.Direction sortDirection = Sort.Direction.fromString(direction);
            Pageable pageable = PageRequest.of(page, size, Sort.by(sortDirection, sort));

            // Parse status param: supports single value or comma-separated list
            List<ApplicationStatus> statuses = null;
            if (status != null && !status.isBlank()) {
                statuses = Arrays.stream(status.split(","))
                        .map(String::trim)
                        .filter(s -> !s.isEmpty())
                        .map(s -> {
                            try { return ApplicationStatus.valueOf(s); }
                            catch (IllegalArgumentException e) {
                                logger.warn("Ignoring unknown application status: {}", s);
                                return null;
                            }
                        })
                        .filter(s -> s != null)
                        .collect(Collectors.toList());
                if (statuses.isEmpty()) statuses = null;
            }

            // Comma-separated, same shape as status. Unlike status there is no enum to validate
            // against — departments are free text on the record — so the values are passed through
            // as given and a department nobody works in simply matches nothing.
            List<String> departments = null;
            if (department != null && !department.isBlank()) {
                departments = Arrays.stream(department.split(","))
                        .map(String::trim)
                        .filter(d -> !d.isEmpty())
                        .collect(Collectors.toList());
                if (departments.isEmpty()) departments = null;
            }

            Page<ApplicationResponse> results =
                    applicationService.searchApplications(search, statuses, departments, pageable, ownerId);
            return ResponseEntity.ok(results);
        } catch (Exception e) {
            logger.error("Error searching applications", e);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                    .body(new ErrorResponse("Internal server error"));
        }
    }

    /**
     * Get applications by applicant
     * GET /api/applications/applicant/{applicantId}
     */
    @GetMapping("/applicant/{applicantId}")
    // Same fault as the applicant endpoints: the role list admitted any candidate and nothing
    // asked whose applications these were.
    @PreAuthorize("hasAnyRole('ADMIN', 'HR_MANAGER', 'RECRUITER', 'HIRING_MANAGER', 'HR_ADMINISTRATOR') "
            + "or @applicantAccess.isSelf(authentication, #applicantId)")
    public ResponseEntity<?> getApplicationsByApplicant(@PathVariable String applicantId) {
        try {
            List<ApplicationResponse> applications = applicationService.getApplicationsByApplicant(applicantId);
            return ResponseEntity.ok(applications);
        } catch (Exception e) {
            logger.error("Error getting applications for applicant {}", applicantId, e);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                    .body(new ErrorResponse("Internal server error"));
        }
    }

    /**
     * Get applications by job ad
     * GET /api/applications/job/{jobAdId}
     */
    @GetMapping("/job/{jobAdId}")
    @PreAuthorize("hasAnyRole('ADMIN', 'HR_MANAGER', 'RECRUITER', 'HIRING_MANAGER', 'HR_ADMINISTRATOR')")
    public ResponseEntity<?> getApplicationsByJobAd(@PathVariable String jobAdId) {
        try {
            List<ApplicationResponse> applications = applicationService.getApplicationsByJobAd(jobAdId);
            return ResponseEntity.ok(applications);
        } catch (Exception e) {
            logger.error("Error getting applications for job {}", jobAdId, e);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                    .body(new ErrorResponse("Internal server error"));
        }
    }

    /**
     * Get applications by status
     * GET /api/applications/status/{status}
     */
    @GetMapping("/status/{status}")
    @PreAuthorize("hasAnyRole('ADMIN', 'HR_MANAGER', 'RECRUITER', 'HIRING_MANAGER', 'HR_ADMINISTRATOR')")
    public ResponseEntity<?> getApplicationsByStatus(@PathVariable ApplicationStatus status) {
        try {
            List<ApplicationResponse> applications = applicationService.getApplicationsByStatus(status);
            return ResponseEntity.ok(applications);
        } catch (Exception e) {
            logger.error("Error getting applications with status {}", status, e);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                    .body(new ErrorResponse("Internal server error"));
        }
    }

    /**
     * Update application status
     * PUT /api/applications/{id}/status
     *
     * Includes HIRING_MANAGER alongside the other roles that already have
     * every read endpoint /applications/manage needs (search, statistics,
     * attention, filter-options on ApplicationManagementController) — this
     * is the single-item Reject / Move-to-Screening action on that same
     * page, so a Hiring Manager who can see an application couldn't act on
     * it. Bulk operations and CSV export stay ADMIN/HR_MANAGER(/RECRUITER)
     * only, unchanged — that tier wasn't part of what was asked for.
     */
    @PutMapping("/{id}/status")
    @PreAuthorize("hasAnyRole('ADMIN', 'HR_MANAGER', 'RECRUITER', 'HIRING_MANAGER')")
    public ResponseEntity<?> updateApplicationStatus(
            Authentication authentication,
            @PathVariable String id,
            @RequestParam ApplicationStatus status,
            @RequestParam(required = false) String notes) {
        try {
            logger.info("Updating application {} to status {}", id, status);
            ApplicationResponse response = applicationService.updateApplicationStatus(
                    id, status, notes, actorResolver.actingUserId(authentication));
            return ResponseEntity.ok(response);
        } catch (IllegalArgumentException e) {
            logger.warn("Failed to update application {} status: {}", id, e.getMessage());
            return ResponseEntity.badRequest().body(new ErrorResponse(e.getMessage()));
        } catch (Exception e) {
            logger.error("Error updating application {} status", id, e);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                    .body(new ErrorResponse("Internal server error"));
        }
    }

    /**
     * Withdraw application
     * POST /api/applications/{id}/withdraw
     *
     * <p>Every other role on this list reaches it purely by role — nothing here checks that
     * {@code id} is the caller's own application, which is a real gap for Applicant and Employee
     * too, just not the one register #140 asked for. INTERVIEWER is scoped on top of that existing
     * gap rather than into it, because the role's read-only boundary is deliberately pinned
     * elsewhere ({@code InterviewerRecordAccessTest}): {@code @applicantAccess.ownsApplication}
     * resolves the application's applicant and compares it to the caller's own, the same email
     * match {@code resolveApplicantId} uses to provision it, so an interviewer can withdraw their
     * own self-application and nothing else.</p>
     */
    @PostMapping("/{id}/withdraw")
    @PreAuthorize("hasAnyRole('ADMIN', 'HR_MANAGER', 'RECRUITER', 'HIRING_MANAGER', 'EXECUTIVE', 'HR_ADMINISTRATOR', 'APPLICANT', 'EMPLOYEE') "
            + "or (hasRole('INTERVIEWER') and @applicantAccess.ownsApplication(authentication, #id))")
    public ResponseEntity<?> withdrawApplication(
            Authentication authentication,
            @PathVariable String id,
            @Valid @RequestBody ApplicationWithdrawRequest request) {
        try {
            logger.info("Withdrawing application {}", id);
            ApplicationResponse response = applicationService.withdrawApplication(
                    id, request, actorResolver.actingUserId(authentication));
            return ResponseEntity.ok(response);
        } catch (IllegalArgumentException e) {
            logger.warn("Failed to withdraw application {}: {}", id, e.getMessage());
            return ResponseEntity.badRequest().body(new ErrorResponse(e.getMessage()));
        } catch (Exception e) {
            logger.error("Error withdrawing application {}", id, e);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                    .body(new ErrorResponse("Internal server error"));
        }
    }

    /**
     * Rate application
     * POST /api/applications/{id}/rate
     */
    @PostMapping("/{id}/rate")
    @PreAuthorize("hasAnyRole('ADMIN', 'HR_MANAGER', 'RECRUITER', 'HIRING_MANAGER')")
    public ResponseEntity<?> rateApplication(
            Authentication authentication,
            @PathVariable String id,
            @RequestParam Integer rating,
            @RequestParam(required = false) String feedback) {
        try {
            logger.info("Rating application {} with {} stars", id, rating);
            ApplicationResponse response = applicationService.rateApplication(
                    id, rating, feedback, actorResolver.actingUserId(authentication));
            return ResponseEntity.ok(response);
        } catch (IllegalArgumentException e) {
            logger.warn("Failed to rate application {}: {}", id, e.getMessage());
            return ResponseEntity.badRequest().body(new ErrorResponse(e.getMessage()));
        } catch (Exception e) {
            logger.error("Error rating application {}", id, e);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                    .body(new ErrorResponse("Internal server error"));
        }
    }

    /**
     * Get documents for an application
     * GET /api/applications/{id}/documents
     *
     * <p>Scoped by {@code requisitionAccess}: a hiring manager may only list documents for an
     * application that sits under a requisition they are named on. Previously this was gated by
     * role alone, so any {@code HIRING_MANAGER} could list — and, once the endpoints below existed,
     * download — any candidate's documents system-wide.
     */
    @GetMapping("/{id}/documents")
    @PreAuthorize("hasAnyRole('ADMIN', 'HR_MANAGER', 'RECRUITER', 'HR_ADMINISTRATOR') "
            + "or @requisitionAccess.maySeeApplicationDocuments(authentication, #id)")
    public ResponseEntity<?> getApplicationDocuments(@PathVariable String id) {
        try {
            List<DocumentResponse> documents = documentRepository.findByApplicationId(id)
                    .stream()
                    .map(DocumentResponse::fromEntity)
                    .collect(Collectors.toList());
            return ResponseEntity.ok(documents);
        } catch (Exception e) {
            logger.error("Error getting documents for application {}", id, e);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                    .body(new ErrorResponse("Internal server error"));
        }
    }

    /**
     * Download one application document's actual bytes.
     * GET /api/applications/{id}/documents/{documentId}/download
     *
     * <p>Did not exist before this — {@link #getApplicationDocuments} returns metadata only, there
     * was no endpoint anywhere that served the file itself for an application-linked document.
     */
    @GetMapping("/{id}/documents/{documentId}/download")
    @PreAuthorize("hasAnyRole('ADMIN', 'HR_MANAGER', 'RECRUITER', 'HR_ADMINISTRATOR') "
            + "or @requisitionAccess.maySeeApplicationDocuments(authentication, #id)")
    public ResponseEntity<?> downloadApplicationDocument(@PathVariable String id, @PathVariable String documentId) {
        try {
            byte[] bytes = applicationDocumentService.downloadDocument(id, documentId);
            return ResponseEntity.ok()
                    .contentType(MediaType.APPLICATION_OCTET_STREAM)
                    .header(HttpHeaders.CONTENT_DISPOSITION, "attachment")
                    .body(bytes);
        } catch (IllegalArgumentException e) {
            logger.warn("Failed to download document {} for application {}: {}", documentId, id, e.getMessage());
            return ResponseEntity.notFound().build();
        } catch (Exception e) {
            logger.error("Error downloading document {} for application {}", documentId, id, e);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                    .body(new ErrorResponse("Internal server error"));
        }
    }

    /**
     * Download several of an application's documents as one zip.
     * POST /api/applications/{id}/documents/bulk-download
     *
     * <p>Mirrors {@code EmployeeController.bulkDownloadDocuments} / {@code
     * EmployeeDocumentService.bulkDownloadAsZip} — the only zip-generation code in the codebase
     * before this, built for employee documents, never for CVs.
     */
    @PostMapping("/{id}/documents/bulk-download")
    @PreAuthorize("hasAnyRole('ADMIN', 'HR_MANAGER', 'RECRUITER', 'HR_ADMINISTRATOR') "
            + "or @requisitionAccess.maySeeApplicationDocuments(authentication, #id)")
    public ResponseEntity<?> bulkDownloadApplicationDocuments(@PathVariable String id,
                                                               @RequestBody List<String> documentIds) {
        try {
            byte[] zip = applicationDocumentService.bulkDownloadAsZip(id, documentIds);
            return ResponseEntity.ok()
                    .contentType(MediaType.APPLICATION_OCTET_STREAM)
                    .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"documents.zip\"")
                    .body(zip);
        } catch (Exception e) {
            logger.error("Error bulk downloading documents for application {}", id, e);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                    .body(new ErrorResponse("Internal server error"));
        }
    }

    /**
     * Check if applicant can apply for job
     * GET /api/applications/can-apply?applicantId={id}&jobAdId={id}
     */
    @GetMapping("/can-apply")
    @PreAuthorize("hasAnyRole('ADMIN', 'HR_MANAGER', 'RECRUITER', 'HIRING_MANAGER', 'INTERVIEWER', 'EXECUTIVE', 'HR_ADMINISTRATOR', 'APPLICANT', 'EMPLOYEE')")
    public ResponseEntity<?> canApplicantApplyForJob(
            @RequestParam String applicantId,
            @RequestParam String jobAdId) {
        try {
            boolean canApply = applicationService.canApplicantApplyForJob(applicantId, jobAdId);
            return ResponseEntity.ok(new CanApplyResponse(canApply));
        } catch (Exception e) {
            logger.error("Error checking if applicant {} can apply for job {}", applicantId, jobAdId, e);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                    .body(new ErrorResponse("Internal server error"));
        }
    }

    /**
     * Get applications requiring action
     * GET /api/applications/requiring-action
     */
    @GetMapping("/requiring-action")
    @PreAuthorize("hasAnyRole('ADMIN', 'HR_MANAGER', 'RECRUITER', 'HIRING_MANAGER', 'HR_ADMINISTRATOR')")
    public ResponseEntity<?> getApplicationsRequiringAction() {
        try {
            List<ApplicationResponse> applications = applicationService.getApplicationsRequiringAction();
            return ResponseEntity.ok(applications);
        } catch (Exception e) {
            logger.error("Error getting applications requiring action", e);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                    .body(new ErrorResponse("Internal server error"));
        }
    }

    /**
     * Get recent applications
     * GET /api/applications/recent?days={days}
     */
    @GetMapping("/recent")
    @PreAuthorize("hasAnyRole('ADMIN', 'HR_MANAGER', 'RECRUITER', 'HIRING_MANAGER', 'HR_ADMINISTRATOR')")
    public ResponseEntity<?> getRecentApplications(@RequestParam(defaultValue = "7") int days) {
        try {
            List<ApplicationResponse> applications = applicationService.getRecentApplications(days);
            return ResponseEntity.ok(applications);
        } catch (Exception e) {
            logger.error("Error getting recent applications", e);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                    .body(new ErrorResponse("Internal server error"));
        }
    }

    /**
     * Delete application
     * DELETE /api/applications/{id}
     */
    @DeleteMapping("/{id}")
    @PreAuthorize("hasAnyRole('ADMIN', 'HR_MANAGER')")
    public ResponseEntity<?> deleteApplication(Authentication authentication, @PathVariable String id) {
        try {
            logger.info("Deleting application {}", id);
            applicationService.deleteApplication(id, actorResolver.actingUserId(authentication));
            return ResponseEntity.noContent().build();
        } catch (IllegalArgumentException e) {
            logger.warn("Failed to delete application {}: {}", id, e.getMessage());
            return ResponseEntity.badRequest().body(new ErrorResponse(e.getMessage()));
        } catch (Exception e) {
            logger.error("Error deleting application {}", id, e);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                    .body(new ErrorResponse("Internal server error"));
        }
    }

    /**
     * Counts for the whole application set.
     * GET /api/applications/summary
     *
     * <p>Separate from the list on purpose: it is not paginated, it returns no records, and every
     * figure on it describes the entire set. The list page's tabs and tiles currently count the
     * twenty rows in hand and present the result as a total.
     */
    @GetMapping("/summary")
    @PreAuthorize("hasAnyRole('ADMIN', 'HR_MANAGER', 'RECRUITER', 'HIRING_MANAGER', 'HR_ADMINISTRATOR')")
    public ResponseEntity<ApplicationSummaryResponse> summary(
            @RequestParam(defaultValue = "false") boolean mine, Authentication authentication) {
        return ResponseEntity.ok(applicationService.summary(actorResolver.ownerFilter(mine, authentication)));
    }

    /**
     * Get application statistics
     * GET /api/applications/statistics
     */
    @GetMapping("/statistics")
    @PreAuthorize("hasAnyRole('ADMIN', 'HR_MANAGER', 'RECRUITER', 'HIRING_MANAGER', 'HR_ADMINISTRATOR')")
    public ResponseEntity<?> getApplicationStatistics() {
        try {
            List<Object[]> statistics = applicationService.getApplicationStatusStatistics();
            return ResponseEntity.ok(statistics);
        } catch (Exception e) {
            logger.error("Error getting application statistics", e);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                    .body(new ErrorResponse("Internal server error"));
        }
    }
}
