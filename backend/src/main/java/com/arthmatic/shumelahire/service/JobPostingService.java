package com.arthmatic.shumelahire.service;

import com.arthmatic.shumelahire.dto.JobPostingCreateRequest;
import com.arthmatic.shumelahire.dto.JobPostingResponse;
import com.arthmatic.shumelahire.dto.JobPostingSummaryResponse;
import com.arthmatic.shumelahire.entity.*;
import com.arthmatic.shumelahire.repository.JobPostingDataRepository;
import com.arthmatic.shumelahire.repository.RequisitionDataRepository;
import com.arthmatic.shumelahire.repository.UserDataRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.stream.Collectors;

@Service
@Transactional
public class JobPostingService {
    
    private static final Logger logger = LoggerFactory.getLogger(JobPostingService.class);

    private final JobPostingDataRepository jobPostingRepository;
    private final AuditLogService auditLogService;
    private final JobViewLedger jobViewLedger;
    private final JobAdSyncService jobAdSyncService;
    private final NotificationService notificationService;
    private final RequisitionDataRepository requisitionRepository;
    private final UserDataRepository userRepository;
    private final HtmlSanitizerService htmlSanitizerService;

    @org.springframework.beans.factory.annotation.Autowired
    private OwnWork ownWork;

    public JobPostingService(JobPostingDataRepository jobPostingRepository,
                             AuditLogService auditLogService,
                             JobViewLedger jobViewLedger,
                             JobAdSyncService jobAdSyncService,
                             NotificationService notificationService,
                             RequisitionDataRepository requisitionRepository,
                             UserDataRepository userRepository,
                             HtmlSanitizerService htmlSanitizerService) {
        this.jobPostingRepository = jobPostingRepository;
        this.auditLogService = auditLogService;
        this.jobViewLedger = jobViewLedger;
        this.jobAdSyncService = jobAdSyncService;
        this.notificationService = notificationService;
        this.requisitionRepository = requisitionRepository;
        this.htmlSanitizerService = htmlSanitizerService;
        this.userRepository = userRepository;
    }

    /**
     * Every posting is approved by a second person, whatever the raiser's seniority. Neither the
     * person who raised it nor the person who submitted it may approve or reject it.
     */
    private static void assertSecondPerson(JobPosting jobPosting, String actorUserId) {
        if (actorUserId == null || actorUserId.isBlank()) {
            throw new IllegalStateException("Your sign-in is not linked to a user, so this decision cannot be recorded.");
        }
        if (jobPosting.isRaisedBy(actorUserId)) {
            throw new IllegalStateException(
                    "You raised this job posting, so another HR Manager or Administrator must decide on it.");
        }
    }

    /**
     * Tells the people who can decide: every HR Manager except whoever raised it, or the
     * Administrators when that leaves nobody.
     */
    private void notifyApprovers(JobPosting jobPosting) {
        List<User> approvers = approversWithRole(User.Role.HR_MANAGER, jobPosting);
        if (approvers.isEmpty()) {
            approvers = approversWithRole(User.Role.ADMIN, jobPosting);
        }
        if (approvers.isEmpty()) {
            logger.warn("Job posting {} is waiting for approval but nobody can approve it", jobPosting.getId());
        }
        approvers.forEach(approver ->
                notificationService.notifyApprovalRequired(approver.getId(), "Job Posting", jobPosting.getTitle()));
    }

    private List<User> approversWithRole(User.Role role, JobPosting jobPosting) {
        return userRepository.findByRole(role).stream()
                .filter(user -> !jobPosting.isRaisedBy(user.getId()))
                .toList();
    }

    /**
     * Controlled advertising: a posting raised from a requisition may only be advertised once that
     * requisition is approved.
     *
     * <p>Deliberately lenient where no requisition is linked. Postings created before requisition
     * linkage existed, or raised outside the requisition process, publish exactly as before — the
     * control applies to what it can actually verify rather than blocking on absent data.</p>
     */
    private void assertRequisitionAuthorises(JobPosting jobPosting) {
        if (!jobPosting.isRequisitionLinked()) {
            return;
        }
        Requisition requisition = requisitionRepository.findById(jobPosting.getRequisitionId()).orElse(null);
        if (requisition == null) {
            logger.warn("Job posting {} references requisition {} which no longer exists; allowing publish",
                    jobPosting.getId(), jobPosting.getRequisitionId());
            return;
        }
        if (requisition.getStatus() != Requisition.RequisitionStatus.APPROVED) {
            throw new IllegalStateException(String.format(
                    "Job posting cannot be advertised: requisition '%s' is %s, not APPROVED.",
                    requisition.getJobTitle() != null ? requisition.getJobTitle() : requisition.getId(),
                    requisition.getStatus()));
        }
    }
    
    /**
     * Create a new job posting
     */
    public JobPostingResponse createJobPosting(JobPostingCreateRequest request, String createdBy) {
        logger.info("Creating job posting: {} by user {}", request.getTitle(), createdBy);
        
        JobPosting jobPosting = new JobPosting();
        mapRequestToEntity(request, jobPosting);
        jobPosting.setCreatedBy(createdBy);
        jobPosting.setStatus(JobPostingStatus.DRAFT);

        // Verification requirements are configured at the requisition, not the posting — a
        // posting only ever inherits what its requisition had set at the moment of creation.
        if (jobPosting.isRequisitionLinked()) {
            requisitionRepository.findById(jobPosting.getRequisitionId()).ifPresent(requisition -> {
                jobPosting.setRequiredCheckTypes(requisition.getRequiredCheckTypes());
                jobPosting.setEnforceCheckCompletion(requisition.getEnforceCheckCompletion());
            });
        }

        // Generate slug
        String slug = generateSlug(request.getTitle());
        jobPosting.setSlug(slug);
        
        JobPosting savedJobPosting = jobPostingRepository.save(jobPosting);
        
        // Log to audit
        auditLogService.logUserAction(createdBy, "JOB_POSTING_CREATED", "JOB_POSTING", savedJobPosting.getId(), 
                                     savedJobPosting.getTitle() + " (ID: " + savedJobPosting.getId() + ")");
        
        logger.info("Job posting created with ID: {}", savedJobPosting.getId());
        
        return JobPostingResponse.fromEntity(savedJobPosting);
    }
    
    // -- Raising a posting from an approved requisition ---------------------------------------

    /**
     * The posting an approved requisition produces, built but not saved.
     *
     * <p>Every field comes from the requisition: the posting screen shows them read-only and only
     * the advertising channels are chosen there. Fields a requisition does not record yet
     * (experience level, positions, deadline, requirements, benefits) take fixed defaults until the
     * requisition captures them; experience level is read from the occupational level where one is
     * recorded.</p>
     */
    public JobPosting draftFromRequisition(Requisition requisition) {
        JobPosting posting = new JobPosting();
        posting.setRequisitionId(requisition.getId());
        posting.setTitle(requisition.getJobTitle());
        posting.setDepartment(requisition.getDepartment());
        posting.setLocation(requisition.getLocation());
        if (requisition.getEmploymentType() != null) {
            posting.setEmploymentType(requisition.getEmploymentType());
        }
        posting.setContractType(requisition.getContractType());
        posting.setExperienceLevel(experienceLevelFor(requisition.getOccupationalLevel()));
        posting.setDescription(requisition.getDescription());
        posting.setSalaryMin(requisition.getSalaryMin());
        posting.setSalaryMax(requisition.getSalaryMax());
        posting.setPositionsAvailable(1);
        posting.setRequiredCheckTypes(requisition.getRequiredCheckTypes());
        posting.setEnforceCheckCompletion(requisition.getEnforceCheckCompletion());
        return posting;
    }

    /**
     * Occupational levels follow the Employment Equity categories. Anything unrecognised, or no
     * level at all, is Mid-Level, the posting form's own default.
     */
    static ExperienceLevel experienceLevelFor(String occupationalLevel) {
        if (occupationalLevel == null) {
            return ExperienceLevel.MID_LEVEL;
        }
        String level = occupationalLevel.toLowerCase();
        if (level.contains("top")) return ExperienceLevel.EXECUTIVE;
        if (level.contains("senior")) return ExperienceLevel.LEAD;
        if (level.contains("professional") || level.contains("middle")) return ExperienceLevel.SENIOR;
        if (level.contains("semi")) return ExperienceLevel.JUNIOR;
        if (level.contains("unskilled")) return ExperienceLevel.ENTRY_LEVEL;
        return ExperienceLevel.MID_LEVEL;
    }

    /** The requisition a posting may be raised from: it must exist and be approved. */
    public Requisition approvedRequisition(String requisitionId) {
        Requisition requisition = requisitionRepository.findById(requisitionId)
                .orElseThrow(() -> new IllegalArgumentException("Requisition not found: " + requisitionId));
        if (requisition.getStatus() != Requisition.RequisitionStatus.APPROVED) {
            throw new IllegalStateException(String.format(
                    "A job posting can only be raised from an approved requisition; '%s' is %s.",
                    requisition.getJobTitle(), requisition.getStatus()));
        }
        return requisition;
    }

    /** Postings already raised from this requisition, so the screen can warn before a duplicate. */
    @Transactional(readOnly = true)
    public List<JobPostingResponse> postingsForRequisition(String requisitionId) {
        return jobPostingRepository.findByRequisitionIdIn(List.of(requisitionId)).stream()
                .map(JobPostingResponse::fromEntity)
                .collect(Collectors.toList());
    }

    /**
     * Create a posting from an approved requisition and submit it for approval.
     *
     * <p>The requisition's approval authorises the hire, not the advert: the posting still needs a
     * second person's approval. The chosen channels are kept on the posting so that approving it
     * can publish it to them; see {@link RequisitionPublishingService#approve}.</p>
     */
    public JobPostingResponse submitFromRequisition(String requisitionId, java.util.Set<JobBoardType> channels,
                                                    String actorUserId) {
        // Without a known raiser there is no way to tell that the approver is somebody else.
        if (actorUserId == null || actorUserId.isBlank()) {
            throw new IllegalStateException("Your sign-in is not linked to a user, so a job posting cannot be raised.");
        }
        Requisition requisition = approvedRequisition(requisitionId);

        JobPosting posting = draftFromRequisition(requisition);
        posting.setSlug(generateSlug(posting.getTitle()));
        posting.setCreatedBy(actorUserId);
        posting.setSubmittedBy(actorUserId);
        posting.setSubmittedForApprovalAt(LocalDateTime.now());
        posting.setStatus(JobPostingStatus.PENDING_APPROVAL);
        posting.setRequestedChannels(channels.stream().map(Enum::name).collect(Collectors.joining(",")));
        JobPosting saved = jobPostingRepository.save(posting);

        auditLogService.logUserAction(actorUserId, "JOB_POSTING_CREATED", "JOB_POSTING", saved.getId(),
                saved.getTitle() + " (ID: " + saved.getId() + ") from requisition '" + requisition.getJobTitle() + "'");
        auditLogService.logUserAction(actorUserId, "JOB_POSTING_SUBMITTED_FOR_APPROVAL", "JOB_POSTING", saved.getId(),
                saved.getTitle() + " (ID: " + saved.getId() + "): To be published to "
                        + channels.stream().map(JobBoardType::getDisplayName).collect(Collectors.joining(", ")));
        notifyApprovers(saved);

        return JobPostingResponse.fromEntity(saved);
    }

    /**
     * Update an existing job posting
     */
    public JobPostingResponse updateJobPosting(String id, JobPostingCreateRequest request, String updatedBy) {
        logger.info("Updating job posting: {} by user {}", id, updatedBy);
        
        JobPosting jobPosting = findJobPostingById(id);
        
        // Check if posting can be edited
        if (!jobPosting.canBeEdited()) {
            throw new IllegalStateException("Job posting cannot be edited in current status: " + jobPosting.getStatus());
        }
        
        mapRequestToEntity(request, jobPosting);
        
        // Update slug if title changed
        if (!jobPosting.getTitle().equals(request.getTitle())) {
            String newSlug = generateSlug(request.getTitle());
            jobPosting.setSlug(newSlug);
        }
        
        JobPosting updatedJobPosting = jobPostingRepository.save(jobPosting);
        
        // Log to audit
        auditLogService.logUserAction(updatedBy, "JOB_POSTING_UPDATED", "JOB_POSTING", updatedJobPosting.getId(), 
                                     updatedJobPosting.getTitle() + " (ID: " + updatedJobPosting.getId() + ")");
        
        logger.info("Job posting updated: {}", id);
        
        return JobPostingResponse.fromEntity(updatedJobPosting);
    }
    

    /**
     * Get job posting by ID
     */
    @Transactional(readOnly = true)
    public JobPostingResponse getJobPosting(String id) {
        JobPosting jobPosting = findJobPostingById(id);
        return JobPostingResponse.fromEntity(jobPosting);
    }
    
    /**
     * Get job posting by slug. Does not count a view.
     *
     * <p>Both a staff screen and the public careers site read postings by slug, and this method
     * used to increment {@code viewsCount} for either — so a recruiter opening a posting to check
     * the wording registered as candidate interest in it. Counting is now the public path's own
     * decision, made through {@link #recordPublicView}.
     */
    @Transactional(readOnly = true)
    public JobPostingResponse getJobPostingBySlug(String slug) {
        JobPosting jobPosting = jobPostingRepository.findBySlug(slug)
                .orElseThrow(() -> new IllegalArgumentException("Job posting not found with slug: " + slug));

        return JobPostingResponse.fromEntity(jobPosting);
    }

    /**
     * Get a published posting for a public visitor, counting the view once per viewer per window.
     *
     * <p>The counter previously incremented on every load with no deduplication and a standing
     * {@code TODO} saying so, which made one candidate refreshing five times read as five people.
     * {@link JobViewLedger} decides whether this viewer has already been counted; the increment
     * happens only when it says no.
     *
     * <p>A failure to count never fails the request. Someone reading a vacancy should not see an
     * error because a statistic could not be written.
     */
    @Transactional(readOnly = true)
    public JobPostingResponse recordPublicView(String slug, String clientIp, String userAgent) {
        JobPosting jobPosting = jobPostingRepository.findBySlug(slug)
                .orElseThrow(() -> new IllegalArgumentException("Job posting not found with slug: " + slug));

        if (jobPosting.getStatus() == JobPostingStatus.PUBLISHED
                && jobViewLedger.claim(jobPosting.getId(), clientIp, userAgent)) {
            jobPostingRepository.incrementViewCount(jobPosting.getId());
        }

        return JobPostingResponse.fromEntity(jobPosting);
    }
    
    /**
     * Search job postings with pagination
     */
    @Transactional(readOnly = true)
    public Page<JobPostingResponse> searchJobPostings(String searchTerm, Pageable pageable) {
        Page<JobPosting> jobPostings;
        
        if (searchTerm != null && !searchTerm.trim().isEmpty()) {
            jobPostings = jobPostingRepository.searchJobPostings(searchTerm, pageable);
        } else {
            jobPostings = jobPostingRepository.findAll(pageable);
        }
        
        return jobPostings.map(JobPostingResponse::fromEntity);
    }
    
    /**
     * Advanced search with filters
     */
    @Transactional(readOnly = true)
    public Page<JobPostingResponse> searchJobPostingsWithFilters(
            String searchTerm, String department, EmploymentType employmentType,
            ExperienceLevel experienceLevel, String location, Boolean remoteWork,
            JobPostingStatus status, Pageable pageable) {
        return searchJobPostingsWithFilters(searchTerm, department, employmentType, experienceLevel,
                location, remoteWork, status, pageable, null, false);
    }

    /**
     * As above, and when {@code ownerId} is given, only that person's own (see {@link OwnWork}).
     * {@code closingSoon} keeps only the adverts {@link #summary} counts as closing soon.
     */
    @Transactional(readOnly = true)
    public Page<JobPostingResponse> searchJobPostingsWithFilters(
            String searchTerm, String department, EmploymentType employmentType,
            ExperienceLevel experienceLevel, String location, Boolean remoteWork,
            JobPostingStatus status, Pageable pageable, String ownerId, boolean closingSoon) {

        boolean narrowed = ownerId != null || closingSoon;
        Page<JobPosting> jobPostings = jobPostingRepository.findJobsWithFilters(
                searchTerm, department, employmentType, experienceLevel,
                location, remoteWork, status, narrowed ? OwnWork.EVERYTHING : pageable);
        if (narrowed) {
            LocalDateTime now = LocalDateTime.now();
            java.util.function.Predicate<JobPosting> keep =
                    ownerId == null ? posting -> true : ownWork.postingFilter(ownerId);
            if (closingSoon) {
                keep = keep.and(posting -> JobPostingSummaryResponse.isClosingSoon(posting, now));
            }
            jobPostings = OwnWork.page(jobPostings.getContent(), keep, pageable);
        }

        return jobPostings.map(JobPostingResponse::fromEntity);
    }
    
    /**
     * Get published jobs for public viewing
     */
    @Transactional(readOnly = true)
    public Page<JobPostingResponse> getPublishedJobs(Pageable pageable) {
        Page<JobPosting> jobPostings = jobPostingRepository.findActivePublishedJobs(LocalDateTime.now(), pageable);
        return jobPostings.map(JobPostingResponse::fromEntity);
    }
    
    /**
     * Every job posting linked to a requisition this Hiring Manager is assigned to — additive
     * alongside {@link #getPublishedJobs}, which stays tenant-wide for every role. Same join
     * {@code ShortlistingService.getMyShortlistedCandidates} already uses: neither
     * {@code hiringManagerId} nor {@code requisitionId} has a dedicated index, so this is a
     * tenant-scoped query plus an in-memory filter, not a new GSI.
     */
    @Transactional(readOnly = true)
    public List<JobPostingResponse> getMyJobPostings(String hiringManagerId) {
        List<String> requisitionIds = requisitionRepository.findByHiringManagerId(hiringManagerId).stream()
                .map(Requisition::getId)
                .toList();
        if (requisitionIds.isEmpty()) return List.of();

        return jobPostingRepository.findByRequisitionIdIn(requisitionIds).stream()
                .map(JobPostingResponse::fromEntity)
                .collect(Collectors.toList());
    }

    /**
     * Get job postings by status
     */
    @Transactional(readOnly = true)
    public List<JobPostingResponse> getJobPostingsByStatus(JobPostingStatus status) {
        List<JobPosting> jobPostings = jobPostingRepository.findByStatusOrderByCreatedAtDesc(status);
        return jobPostings.stream()
                .map(JobPostingResponse::fromEntity)
                .collect(Collectors.toList());
    }
    
    /**
     * Get job postings created by user
     */
    @Transactional(readOnly = true)
    public Page<JobPostingResponse> getJobPostingsByCreator(String createdBy, Pageable pageable) {
        Page<JobPosting> jobPostings = jobPostingRepository.findByCreatedBy(createdBy, pageable);
        return jobPostings.map(JobPostingResponse::fromEntity);
    }
    
    /**
     * Submit job posting for approval
     */
    public JobPostingResponse submitForApproval(String id, String submittedBy) {
        logger.info("Submitting job posting {} for approval by user {}", id, submittedBy);
        
        JobPosting jobPosting = findJobPostingById(id);
        
        if (!jobPosting.canBeSubmittedForApproval()) {
            throw new IllegalStateException("Job posting cannot be submitted for approval in current status: " + jobPosting.getStatus());
        }
        
        jobPosting.setSubmittedForApprovalAt(LocalDateTime.now());
        jobPosting.setSubmittedBy(submittedBy);
        jobPosting.setStatus(JobPostingStatus.PENDING_APPROVAL);

        JobPosting updatedJobPosting = jobPostingRepository.save(jobPosting);

        // Log to audit
        auditLogService.logUserAction(submittedBy, "JOB_POSTING_SUBMITTED_FOR_APPROVAL",
                "JOB_POSTING", updatedJobPosting.getId(),
                updatedJobPosting.getTitle() + " (ID: " + updatedJobPosting.getId() + ")");

        notifyApprovers(updatedJobPosting);

        logger.info("Job posting {} submitted for approval", id);

        return JobPostingResponse.fromEntity(updatedJobPosting);
    }
    
    /**
     * Approve job posting
     */
    public JobPostingResponse approveJobPosting(String id, String approvedBy, String approvalNotes) {
        logger.info("Approving job posting {} by user {}", id, approvedBy);
        
        JobPosting jobPosting = findJobPostingById(id);
        
        if (!jobPosting.canBeApproved()) {
            throw new IllegalStateException("Job posting cannot be approved in current status: " + jobPosting.getStatus());
        }
        assertSecondPerson(jobPosting, approvedBy);
        // Approving can publish straight away, so refuse now rather than after recording an approval.
        assertRequisitionAuthorises(jobPosting);
        
        jobPosting.setStatus(JobPostingStatus.APPROVED);
        jobPosting.setApprovedBy(approvedBy);
        jobPosting.setApprovedAt(LocalDateTime.now());
        jobPosting.setApprovalNotes(approvalNotes);
        
        JobPosting approvedJobPosting = jobPostingRepository.save(jobPosting);
        
        // Log to audit
        auditLogService.logUserAction(approvedBy, "JOB_POSTING_APPROVED", "JOB_POSTING", approvedJobPosting.getId(), 
                                     approvedJobPosting.getTitle() + " (ID: " + approvedJobPosting.getId() + ")");
        
        notificationService.notifyApprovalGranted(jobPosting.getCreatedBy(), "Job Posting", jobPosting.getTitle());

        logger.info("Job posting {} approved", id);

        return JobPostingResponse.fromEntity(approvedJobPosting);
    }
    
    /**
     * Reject job posting
     */
    /**
     * Refuses a posting decision that does not say why.
     *
     * <p>Register #126. Both of these reach a person: a rejection is quoted back to the posting's
     * creator, and a closure ends every live candidacy beneath the posting. A required parameter
     * that accepts the empty string is not a requirement.
     */
    private static void requireReason(String action, String reason) {
        if (reason == null || reason.isBlank()) {
            throw new IllegalArgumentException("A reason is required to " + action + " a job posting.");
        }
    }

    public JobPostingResponse rejectJobPosting(String id, String rejectedBy, String rejectionReason) {
        logger.info("Rejecting job posting {} by user {}", id, rejectedBy);
        
        JobPosting jobPosting = findJobPostingById(id);
        
        if (!jobPosting.canBeRejected()) {
            throw new IllegalStateException("Job posting cannot be rejected in current status: " + jobPosting.getStatus());
        }
        assertSecondPerson(jobPosting, rejectedBy);

        // Register #126: `@RequestParam String rejectionReason` is satisfied by an empty string, and
        // nothing here checked. The workflow panel guarded it client-side; the detail page used a
        // window.prompt; the API itself accepted "". The reason is quoted back to the creator in
        // notifyApprovalDenied below, so an empty one is a notification that states nothing.
        requireReason("reject", rejectionReason);

        jobPosting.setStatus(JobPostingStatus.REJECTED);
        jobPosting.setRejectionReason(rejectionReason);
        jobPosting.setRejectedBy(rejectedBy);
        jobPosting.setRejectedAt(LocalDateTime.now());
        
        JobPosting rejectedJobPosting = jobPostingRepository.save(jobPosting);
        
        // Log to audit
        auditLogService.logUserAction(rejectedBy, "JOB_POSTING_REJECTED", "JOB_POSTING", rejectedJobPosting.getId(), 
                                     rejectedJobPosting.getTitle() + " (ID: " + rejectedJobPosting.getId() + ")");
        
        notificationService.notifyApprovalDenied(jobPosting.getCreatedBy(), "Job Posting", jobPosting.getTitle(), rejectionReason);

        logger.info("Job posting {} rejected", id);

        return JobPostingResponse.fromEntity(rejectedJobPosting);
    }
    
    /**
     * Publish job posting
     */
    public JobPostingResponse publishJobPosting(String id, String publishedBy) {
        return publishJobPosting(id, publishedBy, true, true);
    }

    public JobPostingResponse publishJobPosting(String id, String publishedBy, Boolean channelInternal, Boolean channelExternal) {
        return publishJobPosting(id, publishedBy, channelInternal, channelExternal, null);
    }

    /** @param auditNote added to the audit entry, for a publish that nobody pressed a button for. */
    public JobPostingResponse publishJobPosting(String id, String publishedBy, Boolean channelInternal,
                                                Boolean channelExternal, String auditNote) {
        logger.info("Publishing job posting {} by user {}", id, publishedBy);

        boolean internal = channelInternal == null || channelInternal;
        boolean external = channelExternal == null || channelExternal;
        if (!internal && !external) {
            throw new IllegalArgumentException("At least one of internal or external audience must be enabled");
        }

        JobPosting jobPosting = findJobPostingById(id);

        if (!jobPosting.canBePublished()) {
            throw new IllegalStateException("Job posting cannot be published in current status: " + jobPosting.getStatus());
        }

        assertRequisitionAuthorises(jobPosting);

        jobPosting.setStatus(JobPostingStatus.PUBLISHED);
        jobPosting.setPublishedBy(publishedBy);
        jobPosting.setPublishedAt(LocalDateTime.now());

        JobPosting publishedJobPosting = jobPostingRepository.save(jobPosting);

        // Sync: auto-create or update the corresponding JobAd with the chosen audience
        jobAdSyncService.onJobPostingPublished(publishedJobPosting, internal, external);

        // Log to audit
        auditLogService.logUserAction(publishedBy, "JOB_POSTING_PUBLISHED", "JOB_POSTING", publishedJobPosting.getId(),
                                     publishedJobPosting.getTitle() + " (ID: " + publishedJobPosting.getId() + ")"
                                             + (auditNote == null ? "" : ": " + auditNote));

        notificationService.notifyJobPublished(publishedJobPosting);

        logger.info("Job posting {} published", id);

        return JobPostingResponse.fromEntity(publishedJobPosting);
    }

    /**
     * Unpublish job posting
     */
    public JobPostingResponse unpublishJobPosting(String id, String unpublishedBy) {
        logger.info("Unpublishing job posting {} by user {}", id, unpublishedBy);
        
        JobPosting jobPosting = findJobPostingById(id);
        
        if (!jobPosting.canBeUnpublished()) {
            throw new IllegalStateException("Job posting cannot be unpublished in current status: " + jobPosting.getStatus());
        }
        
        jobPosting.setStatus(JobPostingStatus.UNPUBLISHED);
        jobPosting.setUnpublishedAt(LocalDateTime.now());
        
        JobPosting unpublishedJobPosting = jobPostingRepository.save(jobPosting);

        // Sync: unpublish the corresponding JobAd
        jobAdSyncService.onJobPostingUnpublished(unpublishedJobPosting);

        // Log to audit
        auditLogService.logUserAction(unpublishedBy, "JOB_POSTING_UNPUBLISHED", "JOB_POSTING", unpublishedJobPosting.getId(),
                                     unpublishedJobPosting.getTitle() + " (ID: " + unpublishedJobPosting.getId() + ")");

        logger.info("Job posting {} unpublished", id);

        return JobPostingResponse.fromEntity(unpublishedJobPosting);
    }
    
    /**
     * Close job posting
     */
    public JobPostingResponse closeJobPosting(String id, String closedBy, String closureReason) {
        logger.info("Closing job posting {} by user {}", id, closedBy);
        
        JobPosting jobPosting = findJobPostingById(id);
        
        if (!jobPosting.canBeClosed()) {
            throw new IllegalStateException("Job posting cannot be closed in current status: " + jobPosting.getStatus());
        }

        // Register #126: closing had no reason anywhere — not on the entity, not on the endpoint,
        // not in the audit line — while it ends every live candidacy under the posting and
        // unpublishes the advert. The dialog asked "are you sure" and kept nothing of the answer.
        requireReason("close", closureReason);

        jobPosting.setStatus(JobPostingStatus.CLOSED);
        jobPosting.setClosedAt(LocalDateTime.now());
        jobPosting.setClosureReason(closureReason);
        
        JobPosting closedJobPosting = jobPostingRepository.save(jobPosting);

        // Sync: unpublish the corresponding JobAd
        jobAdSyncService.onJobPostingClosed(closedJobPosting);

        // Log to audit
        auditLogService.logUserAction(closedBy, "JOB_POSTING_CLOSED", "JOB_POSTING", closedJobPosting.getId(),
                                     closedJobPosting.getTitle() + " (ID: " + closedJobPosting.getId() + ")"
                                     + " - " + closureReason);

        notificationService.notifyJobClosed(closedJobPosting);

        logger.info("Job posting {} closed", id);

        return JobPostingResponse.fromEntity(closedJobPosting);
    }

    /**
     * Get jobs requiring approval
     */
    @Transactional(readOnly = true)
    public List<JobPostingResponse> getJobsRequiringApproval() {
        List<JobPosting> jobPostings = jobPostingRepository.findJobsRequiringApproval();
        return jobPostings.stream()
                .map(JobPostingResponse::fromEntity)
                .collect(Collectors.toList());
    }
    
    /**
     * Get featured jobs
     */
    @Transactional(readOnly = true)
    public List<JobPostingResponse> getFeaturedJobs() {
        List<JobPosting> jobPostings = jobPostingRepository.findFeaturedJobs();
        return jobPostings.stream()
                .map(JobPostingResponse::fromEntity)
                .collect(Collectors.toList());
    }
    
    /**
     * Get urgent jobs
     */
    @Transactional(readOnly = true)
    public List<JobPostingResponse> getUrgentJobs() {
        List<JobPosting> jobPostings = jobPostingRepository.findUrgentJobs();
        return jobPostings.stream()
                .map(JobPostingResponse::fromEntity)
                .collect(Collectors.toList());
    }
    
    /**
     * Get job posting statistics
     */
    /**
     * Counts describing the whole advert set.
     *
     * <p>Reads every posting once so the figures agree with each other. The existing
     * {@code getJobPostingStatistics} returns status counts alone, which cannot express the
     * distinction this page turns on: published-and-open versus published-and-expired.
     */
    @Transactional(readOnly = true)
    public JobPostingSummaryResponse summary() {
        return summary(null);
    }

    /** When {@code ownerId} is given, only that person's own adverts (see {@link OwnWork}). */
    @Transactional(readOnly = true)
    public JobPostingSummaryResponse summary(String ownerId) {
        return JobPostingSummaryResponse.from(
                ownerId == null ? jobPostingRepository.findAll() : ownWork.postingsOf(ownerId), LocalDateTime.now());
    }

    @Transactional(readOnly = true)
    public List<Object[]> getJobPostingStatistics() {
        return jobPostingRepository.getJobPostingStatusCounts();
    }
    
    /**
     * Delete job posting (only if in draft or rejected status)
     */
    public void deleteJobPosting(String id, String deletedBy) {
        logger.info("Deleting job posting {} by user {}", id, deletedBy);
        
        JobPosting jobPosting = findJobPostingById(id);
        
        if (jobPosting.getStatus() != JobPostingStatus.DRAFT && jobPosting.getStatus() != JobPostingStatus.REJECTED) {
            throw new IllegalStateException("Job posting can only be deleted in DRAFT or REJECTED status");
        }
        
        // Log to audit before deletion
        auditLogService.logUserAction(deletedBy, "JOB_POSTING_DELETED", "JOB_POSTING", jobPosting.getId(), 
                                     jobPosting.getTitle() + " (ID: " + jobPosting.getId() + ")");
        
        jobPostingRepository.delete(jobPosting);
        
        logger.info("Job posting {} deleted", id);
    }
    
    // Helper methods
    
    JobPosting findJobPostingById(String id) {
        return jobPostingRepository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Job posting not found: " + id));
    }
    
    private void mapRequestToEntity(JobPostingCreateRequest request, JobPosting jobPosting) {
        jobPosting.setRequisitionId(request.getRequisitionId());
        jobPosting.setTitle(request.getTitle());
        jobPosting.setDepartment(request.getDepartment());
        jobPosting.setLocation(request.getLocation());
        jobPosting.setEmploymentType(request.getEmploymentType());
        jobPosting.setExperienceLevel(request.getExperienceLevel());
        jobPosting.setDescription(htmlSanitizerService.sanitize(request.getDescription()));
        jobPosting.setRequirements(htmlSanitizerService.sanitize(request.getRequirements()));
        jobPosting.setResponsibilities(htmlSanitizerService.sanitize(request.getResponsibilities()));
        jobPosting.setQualifications(htmlSanitizerService.sanitize(request.getQualifications()));
        jobPosting.setRequiredSkills(request.getRequiredSkills());
        jobPosting.setPreferredSkills(request.getPreferredSkills());
        jobPosting.setSourcingKeywords(request.getSourcingKeywords());
        jobPosting.setMinEducationLevel(request.getMinEducationLevel());
        jobPosting.setBenefits(htmlSanitizerService.sanitize(request.getBenefits()));
        jobPosting.setSalaryMin(request.getSalaryMin());
        jobPosting.setSalaryMax(request.getSalaryMax());
        jobPosting.setSalaryCurrency(request.getSalaryCurrency());
        jobPosting.setRemoteWorkAllowed(request.getRemoteWorkAllowed());
        jobPosting.setTravelRequired(request.getTravelRequired());
        jobPosting.setApplicationDeadline(request.getApplicationDeadline());
        jobPosting.setPositionsAvailable(request.getPositionsAvailable());
        jobPosting.setInternalNotes(request.getInternalNotes());
        jobPosting.setExternalJobBoards(request.getExternalJobBoards());
        jobPosting.setSeoTitle(request.getSeoTitle());
        jobPosting.setSeoDescription(request.getSeoDescription());
        jobPosting.setSeoKeywords(request.getSeoKeywords());
        jobPosting.setFeatured(request.getFeatured());
        jobPosting.setUrgent(request.getUrgent());
    }
    
    private String generateSlug(String title) {
        String baseSlug = title.toLowerCase()
                .replaceAll("[^a-z0-9\\s-]", "")
                .replaceAll("\\s+", "-")
                .replaceAll("-+", "-")
                .replaceAll("^-|-$", "");
        
        String slug = baseSlug;
        int counter = 1;
        
        while (jobPostingRepository.existsBySlug(slug)) {
            slug = baseSlug + "-" + counter;
            counter++;
        }
        
        return slug;
    }
}