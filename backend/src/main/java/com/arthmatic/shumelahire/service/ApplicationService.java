package com.arthmatic.shumelahire.service;

import com.arthmatic.shumelahire.dto.ApplicationCreateRequest;
import com.arthmatic.shumelahire.dto.ApplicationResponse;
import com.arthmatic.shumelahire.dto.ApplicationWithdrawRequest;
import com.arthmatic.shumelahire.entity.Applicant;
import com.arthmatic.shumelahire.dto.ApplicationSummaryResponse;
import com.arthmatic.shumelahire.entity.Application;
import com.arthmatic.shumelahire.entity.PipelineStage;
import com.arthmatic.shumelahire.entity.PipelineTransition;
import com.arthmatic.shumelahire.entity.StatusStageAlignment;
import com.arthmatic.shumelahire.entity.ApplicationStatus;
import com.arthmatic.shumelahire.entity.TransitionType;
import com.arthmatic.shumelahire.repository.ApplicantDataRepository;
import com.arthmatic.shumelahire.repository.ApplicationDataRepository;
import com.arthmatic.shumelahire.repository.JobPostingDataRepository;
import com.arthmatic.shumelahire.repository.PipelineTransitionDataRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

@Service
@Transactional
public class ApplicationService {

    private static final Logger logger = LoggerFactory.getLogger(ApplicationService.class);

    private final ApplicationDataRepository applicationRepository;
    private final ApplicantDataRepository applicantRepository;
    private final AuditLogService auditLogService;
    private final NotificationService notificationService;

    @Autowired
    private OwnWork ownWork;

    public ApplicationService(ApplicationDataRepository applicationRepository,
                             ApplicantDataRepository applicantRepository,
                             AuditLogService auditLogService,
                             NotificationService notificationService) {
        this.applicationRepository = applicationRepository;
        this.applicantRepository = applicantRepository;
        this.auditLogService = auditLogService;
        this.notificationService = notificationService;
    }

    /**
     * Optional so a deployment with no retention policy is not a wiring failure, and so services
     * constructed directly in unit tests do not need it. Guarded at every call site.
     */
    @Autowired(required = false)
    private TalentPoolRetentionService talentPoolRetentionService;

    /**
     * Field-injected (not constructor) so the two existing tests that construct this class
     * directly don't need updating — neither exercises {@link #updateApplicationStatus}, the only
     * caller. Always present in production via Spring.
     */
    @Autowired
    private ApplicationLifecycleGuard applicationLifecycleGuard;

    /**
     * Field-injected for the same reason as {@link #applicationLifecycleGuard} above. Register
     * item #63 (IDC talent response): this endpoint — the one the record page's status buttons
     * actually call — moved {@code pipelineStage} without ever writing a {@link PipelineTransition}
     * row, so every pipeline analytics endpoint (bottlenecks, rejections, time-to-hire) was reading
     * a table real usage never populated. {@code PipelineService} already builds this row correctly
     * for its own (unused) move endpoint; this mirrors that shape rather than introducing a second
     * one.
     */
    @Autowired
    private PipelineTransitionDataRepository pipelineTransitionRepository;

    @Autowired
    private RequisitionTeamNotifier teamNotifier;

    /** Optional for the same reason; without it applications are returned as stored. */
    @Autowired(required = false)
    private ApplicationJobDetailsResolver jobDetailsResolver;

    void setJobDetailsResolver(ApplicationJobDetailsResolver jobDetailsResolver) {
        this.jobDetailsResolver = jobDetailsResolver;
    }

    /**
     * Optional for the same reason as {@link #jobDetailsResolver} — without it, requisitionId on
     * the response is simply left null, which is the field's own documented default.
     */
    @Autowired(required = false)
    private JobPostingDataRepository jobPostingRepository;

    void setJobPostingRepository(JobPostingDataRepository jobPostingRepository) {
        this.jobPostingRepository = jobPostingRepository;
    }


    /**
     * Submit a new job application
     */
    public ApplicationResponse submitApplication(ApplicationCreateRequest request) {
        logger.info("Submitting application for applicant {} to job {}",
                   request.getApplicantId(), request.getJobAdId());

        // Validate applicant exists
        Applicant applicant = findApplicantById(request.getApplicantId());

        // Check if applicant has already applied for this job
        if (applicationRepository.existsByApplicantIdAndJobPostingId(request.getApplicantId(), request.getJobAdId())) {
            throw new IllegalArgumentException("Applicant has already applied for this job");
        }

        // Create new application
        Application application = new Application();
        application.setApplicant(applicant);
        application.setJobPostingId(request.getJobAdId()); // Map jobAdId to jobPostingId
        application.setJobTitle(request.getJobTitle());
        application.setDepartment(request.getDepartment());
        // The signed-in apply page posts only the job id. Record what the job is, so every list
        // that reads the application (the candidate's, the recruiter's) can name it.
        if (jobDetailsResolver != null && (isBlank(request.getJobTitle()) || isBlank(request.getDepartment()))) {
            ApplicationJobDetailsResolver.JobDetails job = jobDetailsResolver.resolve(request.getJobAdId());
            if (isBlank(application.getJobTitle())) application.setJobTitle(job.title());
            if (isBlank(application.getDepartment())) application.setDepartment(job.department());
        }
        application.setCoverLetter(request.getCoverLetter());
        application.setApplicationSource(request.getApplicationSource());
        application.setStatus(ApplicationStatus.SUBMITTED);
        application.setReferralSource(request.getReferralSource());
        application.setPrivacyConsentAt(request.getPrivacyConsentAt());

        Application savedApplication = applicationRepository.save(application);

        // Send notification
        notificationService.notifyApplicationSubmitted(savedApplication);

        // Applying again is the clearest engagement signal there is. Without this, a candidate who
        // reapplied every year would still age out of the talent pool on the date they first joined.
        if (talentPoolRetentionService != null) {
            talentPoolRetentionService.recordEngagement(
                    request.getApplicantId(), "submitted an application");
        }

        // Log to audit
        auditLogService.logUserAction(request.getApplicantId(), "APPLICATION_SUBMITTED", "APPLICATION", savedApplication.getId(),
                                     "Job: " + request.getJobTitle() + " (ID: " + request.getJobAdId() + ")");

        logger.info("Application submitted with ID: {}", savedApplication.getId());

        ApplicationResponse response = ApplicationResponse.fromEntity(savedApplication);
        response.setCanCreateOffer(applicationLifecycleGuard.canTransitionWithin(
                savedApplication, PipelineStage.REFERENCE_CHECK, PipelineStage.OFFER_NEGOTIATION));
        return response;
    }

    /**
     * Get application by ID
     */
    @Transactional(readOnly = true)
    public ApplicationResponse getApplication(String id) {
        return withJobDetails(List.of(toResponse(findApplicationById(id)))).get(0);
    }

    /**
     * How long since the last view counts as the same sitting — register #53. Within this window,
     * the same viewer re-opening the record updates {@code lastViewedAt} but does not add a second
     * audit entry; a different viewer, or this window elapsing, always does.
     */
    private static final long VIEW_AUDIT_DEBOUNCE_MINUTES = 15;

    /**
     * Records that {@code actorUserId} just opened this application — register #53.
     *
     * <p>Two tiers, deliberately different mechanisms: {@code lastViewedAt}/{@code lastViewedByName}
     * on the entity itself are stamped unconditionally, every call, including a viewer re-opening
     * their own last-viewed record — "last viewed" means exactly that. The {@code AuditLogService}
     * entry is debounced (see {@link #VIEW_AUDIT_DEBOUNCE_MINUTES}) so a popular candidate's trail
     * stays "who has looked at this, and when did attention change hands" rather than five rows for
     * one recruiter's five re-opens in one sitting.</p>
     *
     * <p>Called from the controller after the read has already succeeded, not from
     * {@link #getApplication}, so a read-only query method does not silently also write. Best
     * effort throughout: any failure here — including the application having disappeared between
     * the read and this call — is logged and swallowed, never allowed to turn a successful read
     * into a 500.</p>
     */
    public void recordView(String applicationId, String actorUserId, String actorName) {
        try {
            Application application = findApplicationById(applicationId);

            boolean differentViewer = !java.util.Objects.equals(application.getLastViewedByUserId(), actorUserId);
            boolean windowElapsed = application.getLastViewedAt() == null
                    || application.getLastViewedAt()
                            .isBefore(LocalDateTime.now().minusMinutes(VIEW_AUDIT_DEBOUNCE_MINUTES));

            application.setLastViewedAt(LocalDateTime.now());
            application.setLastViewedByUserId(actorUserId);
            application.setLastViewedByName(actorName);
            applicationRepository.save(application);

            if (differentViewer || windowElapsed) {
                auditLogService.logUserAction(actor(actorUserId), "APPLICATION_VIEWED", "APPLICATION", applicationId,
                        String.format("Viewed by %s", actorName != null && !actorName.isBlank()
                                ? actorName : "an unidentified user"));
            }
        } catch (Exception e) {
            logger.error("Could not record view for application {}", applicationId, e);
        }
    }

    /**
     * Get applications by applicant
     */
    @Transactional(readOnly = true)
    public List<ApplicationResponse> getApplicationsByApplicant(String applicantId) {
        List<Application> applications = applicationRepository.findByApplicantIdOrderBySubmittedAtDesc(applicantId);
        hydrateApplicants(applications);
        return withJobDetails(applications.stream()
                .map(ApplicationResponse::fromEntity)
                .collect(Collectors.toList()));
    }

    /**
     * Fills in the job each application is for — title, department, location, type and
     * description — from its posting or advert. Applications filed by the signed-in form before
     * the title was stored carry none of it, which left the candidate's list naming no jobs.
     * One lookup per distinct job, not per application.
     */
    List<ApplicationResponse> withJobDetails(List<ApplicationResponse> responses) {
        if (jobDetailsResolver == null || responses.isEmpty()) return responses;
        Map<String, ApplicationJobDetailsResolver.JobDetails> cache = new HashMap<>();
        for (ApplicationResponse response : responses) {
            String jobId = response.getJobAdId();
            if (jobId == null) continue;
            ApplicationJobDetailsResolver.JobDetails job = cache.computeIfAbsent(jobId, jobDetailsResolver::resolve);
            if (isBlank(response.getJobTitle())) response.setJobTitle(job.title());
            if (isBlank(response.getDepartment())) response.setDepartment(job.department());
            response.setLocation(job.location());
            response.setEmploymentType(job.employmentType());
            response.setJobDescription(job.description());
            response.setRequirements(job.requirements());
            response.setBenefits(job.benefits());
            response.setClosingDate(job.closingDate());
        }
        return responses;
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    /**
     * Get applications by job ad
     */
    @Transactional(readOnly = true)
    public List<ApplicationResponse> getApplicationsByJobAd(String jobAdId) {
        List<Application> applications = applicationRepository.findByJobPostingIdOrderBySubmittedAtDesc(jobAdId);
        hydrateApplicants(applications);
        return applications.stream()
                .map(ApplicationResponse::fromEntity)
                .collect(Collectors.toList());
    }

    /**
     * Search applications with pagination and optional status filter
     */
    @Transactional(readOnly = true)
    public Page<ApplicationResponse> searchApplications(String searchTerm, ApplicationStatus status, Pageable pageable) {
        return searchApplications(searchTerm, status != null ? List.of(status) : null, pageable);
    }

    @Transactional(readOnly = true)
    public Page<ApplicationResponse> searchApplications(String searchTerm, List<ApplicationStatus> statuses, Pageable pageable) {
        return searchApplications(searchTerm, statuses, null, pageable);
    }

    /**
     * Search, filter and page the application set.
     *
     * <p><b>Department filtering was implemented and unreachable.</b>
     * {@code searchApplicationsFiltered} takes a {@code departments} argument and every caller
     * passed {@code null} for it, so the applications list filtered by department in the browser,
     * across the twenty rows it had loaded — which silently means "of this page". It now filters
     * the whole set, server-side, like every other filter here.
     */
    @Transactional(readOnly = true)
    public Page<ApplicationResponse> searchApplications(String searchTerm, List<ApplicationStatus> statuses,
                                                        List<String> departments, Pageable pageable) {
        return searchApplications(searchTerm, statuses, departments, pageable, null);
    }

    /** As above, and when {@code ownerId} is given, only that person's own work (see {@link OwnWork}). */
    @Transactional(readOnly = true)
    public Page<ApplicationResponse> searchApplications(String searchTerm, List<ApplicationStatus> statuses,
                                                        List<String> departments, Pageable requested,
                                                        String ownerId) {
        Pageable pageable = ownerId == null ? requested : OwnWork.EVERYTHING;
        Page<Application> applications;

        boolean filtered = (statuses != null && !statuses.isEmpty())
                || (departments != null && !departments.isEmpty());
        boolean searching = searchTerm != null && !searchTerm.trim().isEmpty();

        if (filtered) {
            // The only path that honours every filter together. Taken whenever any structured
            // filter is present, not only when a status is — a department on its own used to fall
            // through to the unfiltered query and quietly return everything.
            List<Application> matches = applicationRepository.searchApplicationsFiltered(
                    searchTerm, statuses, departments, null, null, null, null, null);
            int start = (int) pageable.getOffset();
            int end = Math.min(start + pageable.getPageSize(), matches.size());
            List<Application> pageContent = start < matches.size() ? matches.subList(start, end) : List.of();
            applications = new PageImpl<>(pageContent, pageable, matches.size());
        } else if (searching) {
            applications = applicationRepository.searchApplications(searchTerm, pageable);
        } else {
            applications = applicationRepository.findAll(pageable);
        }
        if (ownerId != null) {
            applications = OwnWork.page(applications.getContent(), ownWork.applicationsOf(ownerId), requested);
        }

        hydrateApplicants(applications.getContent());
        Map<String, String> requisitionIdsByJobPostingId = resolveRequisitionIds(applications.getContent());
        return applications.map(application -> {
            ApplicationResponse response = ApplicationResponse.fromEntity(application);
            response.setCanScheduleInterview(applicationLifecycleGuard.canTransitionWithin(
                    application, PipelineStage.APPLICATION_RECEIVED, PipelineStage.FINAL_INTERVIEW));
            response.setRequisitionId(requisitionIdsByJobPostingId.get(application.getJobPostingId()));
            return response;
        });
    }

    /**
     * Get applications by status
     */
    @Transactional(readOnly = true)
    public List<ApplicationResponse> getApplicationsByStatus(ApplicationStatus status) {
        List<Application> applications = applicationRepository.findByStatusOrderBySubmittedAtDesc(status);
        hydrateApplicants(applications);
        return applications.stream()
                .map(ApplicationResponse::fromEntity)
                .collect(Collectors.toList());
    }

    /**
     * Update application status
     */
    public ApplicationResponse updateApplicationStatus(String id, ApplicationStatus newStatus, String notes) {
        return updateApplicationStatus(id, newStatus, notes, null);
    }

    /**
     * Move an application to another status, recording who did it.
     *
     * <p>The audit entry used to name {@code application.getApplicant().getId()} as the acting
     * user, because this method took no actor and that was the only id in reach — so the trail
     * stated that each candidate screened, advanced and rejected themselves. That is worse than
     * absent attribution: it is present and wrong, and it is why the application record page shows
     * no names against its stages.
     *
     * @param actorUserId the authenticated user taking the action, or null for an internal call
     */
    public ApplicationResponse updateApplicationStatus(String id, ApplicationStatus newStatus, String notes,
                                                       String actorUserId) {
        logger.info("Updating application {} to status {}", id, newStatus);

        Application application = findApplicationById(id);

        // Validate status transition
        if (!application.getStatus().canTransitionTo(newStatus)) {
            throw new IllegalArgumentException(
                String.format("Cannot transition from %s to %s",
                             application.getStatus(), newStatus));
        }

        // Register #126: ending a candidacy has to say why. Checked here rather than in the
        // controller because the bulk endpoint reaches the same decision by a different route, and
        // a rule enforced on one path only is the dual-write-path gap this codebase has already had
        // once (PR #420).
        requireReasonForEnding(newStatus, notes);

        ApplicationStatus oldStatus = application.getStatus();
        PipelineStage previousStage = application.getPipelineStage();
        LocalDateTime previousStageEnteredAt = application.getPipelineStageEnteredAt();
        application.setStatus(newStatus);
        alignPipelineStage(application, newStatus);

        // The fix for the dual-write-path gap: this endpoint used to apply the new status (and
        // drag pipelineStage along with it) without ever checking shortlisting, interview
        // completion, or background-check clearance — all of which the pipeline board's own move
        // endpoint already enforces. Same gate, same rules, regardless of which endpoint moved it.
        applicationLifecycleGuard.requireTransitionPreconditions(application, previousStage, application.getPipelineStage());

        // Set additional fields based on status.
        //
        // Register #126: every setter below reads through retaining(). `notes` is
        // `@RequestParam(required = false)` and the record page sent nothing at all, so each of
        // these was a blind overwrite — a second transition with no notes wiped whatever the first
        // one recorded. REJECTED was how it was found (the dialog promising "this is final" while
        // storing a null reason), but INTERVIEW_COMPLETED was the costly one: it erased a panel's
        // written feedback. An absent `notes` means "the caller said nothing", which is not the
        // same statement as "the stored value is wrong", and only the second justifies a write.
        switch (newStatus) {
            case SUBMITTED:
                // Initial submission - no additional fields needed
                break;
            case SCREENING:
                application.setScreeningNotes(retaining(application.getScreeningNotes(), notes));
                break;
            case INTERVIEW_SCHEDULED:
                // Interview scheduling - no additional fields needed
                break;
            case INTERVIEW_COMPLETED:
                application.setInterviewFeedback(retaining(application.getInterviewFeedback(), notes));
                break;
            case REFERENCE_CHECK:
                // Reference check - no additional fields needed
                break;
            case REJECTED:
                application.setRejectionReason(retaining(application.getRejectionReason(), notes));
                break;
            case OFFERED:
            case OFFER_PENDING:
                application.setOfferDetails(retaining(application.getOfferDetails(), notes));
                break;
            case OFFER_ACCEPTED:
                application.setOfferDetails(retaining(application.getOfferDetails(), notes));
                break;
            case OFFER_DECLINED:
                application.setRejectionReason(retaining(application.getRejectionReason(), notes));
                break;
            case HIRED:
                // Set start date if provided in notes
                break;
            case WITHDRAWN:
                // The timestamp is set either way: the withdrawal happened whether or not anyone
                // said why, so this one cannot simply be skipped when notes are absent.
                application.setWithdrawalReason(retaining(application.getWithdrawalReason(), notes));
                application.setWithdrawnAt(LocalDateTime.now());
                break;
        }

        Application updatedApplication = applicationRepository.save(application);

        // Send status change notification
        notificationService.notifyStatusChange(updatedApplication, oldStatus);
        teamNotifier.candidateStatusChanged(updatedApplication, previousStage, newStatus);

        // Log to audit
        auditLogService.logUserAction(actor(actorUserId), "STATUS_UPDATED", "APPLICATION", id,
                                     String.format("From %s to %s - %s", oldStatus, newStatus,
                                                  notes != null ? notes : "No notes"));

        recordPipelineTransition(updatedApplication, previousStage, previousStageEnteredAt, newStatus,
                                 notes, actorUserId);

        logger.info("Application {} status updated to {}", id, newStatus);

        return toResponse(updatedApplication);
    }

    /**
     * The incoming note where one was supplied, otherwise whatever is already stored.
     *
     * <p>Register #126. {@code ApplicationManagementService}'s bulk path has guarded on non-blank
     * since it was written; this single-application path never did, which is the whole reason a
     * reject could erase the reason a previous reject recorded. Blank counts as absent — an empty
     * textarea is a caller saying nothing, not a caller asking for the stored value to be cleared.
     *
     * <p>Clearing a reason on purpose is therefore not expressible here, by design: no screen
     * offers it, and silently supporting it through an empty string is how the erasure went
     * unnoticed in the first place.
     */
    private static String retaining(String existing, String incoming) {
        return (incoming == null || incoming.isBlank()) ? existing : incoming;
    }

    /**
     * Refuses an ending that does not say why.
     *
     * <p>Register #126. Shared with {@code ApplicationManagementService}'s bulk path via
     * {@link ApplicationStatus#requiresReason()}, so a reason cannot be skipped by choosing the
     * other endpoint. {@code HIRED} is terminal but exempt — see that method for why.
     *
     * <p>{@code IllegalArgumentException} rather than a bespoke type: the controller already maps
     * it to a 400 with the message intact, which is what the client renders.
     */
    static void requireReasonForEnding(ApplicationStatus newStatus, String reason) {
        if (newStatus != null && newStatus.requiresReason() && (reason == null || reason.isBlank())) {
            throw new IllegalArgumentException(
                    "A reason is required to set an application to " + newStatus.getDisplayName()
                            + ". This ends the candidacy and the reason is recorded against it.");
        }
    }

    /**
     * Writes the structured history row the pipeline analytics endpoints actually read — see
     * register item #63. Only written when the stage genuinely moved: a status update that leaves
     * {@code pipelineStage} unchanged (e.g. attaching notes without progressing) isn't a transition.
     */
    private void recordPipelineTransition(Application application, PipelineStage fromStage,
                                          LocalDateTime fromStageEnteredAt, ApplicationStatus newStatus,
                                          String notes, String actorUserId) {
        PipelineStage toStage = application.getPipelineStage();
        if (Objects.equals(fromStage, toStage)) {
            return;
        }

        TransitionType transitionType = switch (newStatus) {
            case REJECTED -> TransitionType.REJECTION;
            case WITHDRAWN -> TransitionType.WITHDRAWAL;
            default -> TransitionType.PROGRESSION;
        };

        PipelineTransition transition = new PipelineTransition(
                application, fromStage, toStage, transitionType, actor(actorUserId));
        transition.setNotes(notes);
        if (transitionType.requiresReason()) {
            transition.setReason(notes);
        }
        if (fromStage != null && fromStageEnteredAt != null) {
            transition.setDurationInPreviousStageHours(
                    ChronoUnit.HOURS.between(fromStageEnteredAt, LocalDateTime.now()));
        }

        pipelineTransitionRepository.save(transition);
    }

    /**
     * The id to record as the actor.
     *
     * <p>"SYSTEM" when there is no authenticated user — an internal or scheduled call. Never the
     * candidate: an unattributable action is honestly unattributed, whereas naming the subject of
     * the record produces a trail that is confidently wrong.
     */
    private static String actor(String actorUserId) {
        return actorUserId != null && !actorUserId.isBlank() ? actorUserId : "SYSTEM";
    }

    /**
     * Keep the pipeline stage from contradicting the status this method just set.
     *
     * <p>This method previously moved {@code status} alone. An application also carries
     * {@code pipelineStage} and {@code pipelineStageEnteredAt}, which {@code PipelineService} and
     * {@code ApplicationManagementService} maintain — so advancing a candidate here left the
     * pipeline board showing them at the stage they had already left, with an entry timestamp that
     * no longer described anything.
     *
     * <p>Only a genuine contradiction moves the stage. A candidate a recruiter placed at
     * {@code PANEL_INTERVIEW} stays there when someone marks {@code INTERVIEW_COMPLETED}, because
     * the status cannot tell you which round it was and demoting them to {@code FIRST_INTERVIEW}
     * would lose information the pipeline had. See {@link StatusStageAlignment}.
     */
    private void alignPipelineStage(Application application, ApplicationStatus newStatus) {
        if (!StatusStageAlignment.needsAlignment(application.getPipelineStage(), newStatus)) {
            return;
        }
        PipelineStage aligned = StatusStageAlignment.canonicalStage(newStatus);
        application.setPipelineStage(aligned);
        // Restamped only on an actual move: this field means "when this stage was entered", not
        // "when this record was last written".
        application.setPipelineStageEnteredAt(LocalDateTime.now());
        logger.info("Application {} pipeline stage aligned to {} for status {}",
                application.getId(), aligned, newStatus);
    }

    /**
     * Counts describing the whole application set.
     *
     * <p>Reads every status once and derives the headline figures from the same result rather than
     * counting and then reading again — on the DynamoDB backend {@code countByStatus} runs the same
     * index query as fetching and calls {@code size()}, so counting is not the cheaper operation.
     */
    public ApplicationSummaryResponse summary() {
        return summary(null);
    }

    /** The same counts, over one person's own work when {@code ownerId} is given. */
    public ApplicationSummaryResponse summary(String ownerId) {
        java.util.function.Predicate<Application> own = ownerId == null ? a -> true : ownWork.applicationsOf(ownerId);
        Map<ApplicationStatus, List<Application>> byStatus = new EnumMap<>(ApplicationStatus.class);
        for (ApplicationStatus status : ApplicationStatus.values()) {
            byStatus.put(status, applicationRepository.findByStatusOrderBySubmittedAtDesc(status).stream()
                    .filter(own).toList());
        }
        return ApplicationSummaryResponse.from(byStatus, LocalDateTime.now());
    }

    /**
     * Withdraw application
     */
    public ApplicationResponse withdrawApplication(String id, ApplicationWithdrawRequest request) {
        return withdrawApplication(id, request, null);
    }

    /** Withdraw an application. The actor may be the candidate or a recruiter — either is recorded. */
    public ApplicationResponse withdrawApplication(String id, ApplicationWithdrawRequest request,
                                                   String actorUserId) {
        logger.info("Withdrawing application {}", id);

        Application application = findApplicationById(id);

        // Check if application can be withdrawn
        if (!application.canBeWithdrawn()) {
            throw new IllegalArgumentException(
                "Application cannot be withdrawn in current status: " + application.getStatus());
        }

        application.setStatus(ApplicationStatus.WITHDRAWN);
        application.setWithdrawnAt(LocalDateTime.now());
        application.setWithdrawalReason(request.getReason());

        Application withdrawnApplication = applicationRepository.save(application);

        // Send withdrawal notification
        notificationService.notifyApplicationWithdrawn(withdrawnApplication);

        // Log to audit
        auditLogService.logUserAction(actor(actorUserId), "APPLICATION_WITHDRAWN", "APPLICATION", id,
                                     "Reason: " + request.getReason());

        logger.info("Application {} withdrawn", id);

        return toResponse(withdrawnApplication);
    }

    /**
     * Rate application
     */
    public ApplicationResponse rateApplication(String id, Integer rating, String feedback) {
        return rateApplication(id, rating, feedback, null);
    }

    /** Rate an application. A candidate cannot rate themselves; the actor is the reviewer. */
    public ApplicationResponse rateApplication(String id, Integer rating, String feedback,
                                               String actorUserId) {
        logger.info("Rating application {} with {} stars", id, rating);

        if (rating < 1 || rating > 5) {
            throw new IllegalArgumentException("Rating must be between 1 and 5");
        }

        Application application = findApplicationById(id);
        application.setRating(rating);

        if (feedback != null) {
            application.setInterviewFeedback(feedback);
        }

        Application ratedApplication = applicationRepository.save(application);

        // Log to audit
        auditLogService.logUserAction(actor(actorUserId), "APPLICATION_RATED", "APPLICATION", id,
                                     rating + " stars - " + (feedback != null ? feedback : "No feedback"));

        logger.info("Application {} rated with {} stars", id, rating);

        return toResponse(ratedApplication);
    }

    /**
     * Get applications requiring action
     */
    @Transactional(readOnly = true)
    public List<ApplicationResponse> getApplicationsRequiringAction() {
        List<Application> applications = applicationRepository.findApplicationsRequiringAction();
        hydrateApplicants(applications);
        return applications.stream()
                .map(ApplicationResponse::fromEntity)
                .collect(Collectors.toList());
    }

    /**
     * Get application statistics by status
     */
    @Transactional(readOnly = true)
    public List<Object[]> getApplicationStatusStatistics() {
        return applicationRepository.getApplicationStatusCounts();
    }

    /**
     * Check if applicant can apply for job
     */
    @Transactional(readOnly = true)
    public boolean canApplicantApplyForJob(String applicantId, String jobAdId) {
        return !applicationRepository.existsByApplicantIdAndJobPostingId(applicantId, jobAdId);
    }

    /**
     * Delete application completely
     */
    public void deleteApplication(String id) {
        deleteApplication(id, null);
    }

    /** Delete an application, recording the administrator who did it rather than its subject. */
    public void deleteApplication(String id, String actorUserId) {
        logger.info("Deleting application {}", id);

        Application application = findApplicationById(id);

        // Check if application can be deleted (not in certain final states)
        if (application.getStatus() == ApplicationStatus.HIRED ||
            application.getStatus() == ApplicationStatus.OFFERED) {
            throw new IllegalArgumentException(
                "Cannot delete application in status: " + application.getStatus());
        }

        // Delete the application and associated data
        applicationRepository.delete(application);

        // Log to audit
        auditLogService.logUserAction(actor(actorUserId), "APPLICATION_DELETED", "APPLICATION", id,
                                     "Job: " + application.getJobTitle() + " (ID: " + application.getJobPostingId() + ")");

        logger.info("Application {} deleted", id);
    }

    /**
     * Get recent applications
     */
    @Transactional(readOnly = true)
    public List<ApplicationResponse> getRecentApplications(int days) {
        LocalDateTime since = LocalDateTime.now().minusDays(days);
        List<Application> applications = applicationRepository.findRecentApplications(since);
        hydrateApplicants(applications);
        return applications.stream()
                .map(ApplicationResponse::fromEntity)
                .collect(Collectors.toList());
    }

    // ── Applicant hydration ─────────────────────────────────────────────────

    /**
     * Map one application with its applicant hydrated.
     *
     * <p>The repository returns the applicant as an id-only stub. The list paths hydrate it; the
     * single-record paths did not, so the application record page titled every candidate
     * "Unknown candidate".
     */
    private ApplicationResponse toResponse(Application application) {
        hydrateApplicants(List.of(application));
        ApplicationResponse response = ApplicationResponse.fromEntity(application);
        response.setCanCreateOffer(applicationLifecycleGuard.canTransitionWithin(
                application, PipelineStage.REFERENCE_CHECK, PipelineStage.OFFER_NEGOTIATION));
        response.setCanScheduleInterview(applicationLifecycleGuard.canTransitionWithin(
                application, PipelineStage.APPLICATION_RECEIVED, PipelineStage.FINAL_INTERVIEW));
        return response;
    }

    /**
     * Populate full Applicant data on applications that only have a stub (ID-only) applicant.
     */
    private void hydrateApplicants(List<Application> applications) {
        if (applications == null || applications.isEmpty()) return;

        Set<String> applicantIds = applications.stream()
                .filter(app -> app.getApplicant() != null && app.getApplicant().getId() != null
                        && app.getApplicant().getName() == null)
                .map(app -> app.getApplicant().getId())
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        if (applicantIds.isEmpty()) return;

        Map<String, Applicant> applicantMap = new HashMap<>();
        for (String id : applicantIds) {
            applicantRepository.findById(id).ifPresent(a -> applicantMap.put(a.getId(), a));
        }

        for (Application app : applications) {
            if (app.getApplicant() != null && app.getApplicant().getId() != null) {
                Applicant full = applicantMap.get(app.getApplicant().getId());
                if (full != null) {
                    app.setApplicant(full);
                }
            }
        }
    }

    /**
     * jobPostingId -> requisitionId, for every distinct job posting across the given applications
     * — one {@code findById} per distinct posting, not one per application, so a 200-row search
     * result costs at most a few dozen lookups rather than 200. Requires {@link #jobPostingRepository}
     * (optional, same reason as {@link #jobDetailsResolver}); returns an empty map without it.
     */
    private Map<String, String> resolveRequisitionIds(List<Application> applications) {
        // A plain HashMap, not Map.of() — the caller looks this up with application.getJobPostingId(),
        // which is null for any application with no posting attached, and Map.of()'s immutable maps
        // throw NullPointerException on a null key where HashMap just returns null.
        Map<String, String> requisitionIdByJobPostingId = new HashMap<>();
        if (jobPostingRepository == null || applications == null || applications.isEmpty()) {
            return requisitionIdByJobPostingId;
        }

        Set<String> jobPostingIds = applications.stream()
                .map(Application::getJobPostingId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        if (jobPostingIds.isEmpty()) return requisitionIdByJobPostingId;

        for (String jobPostingId : jobPostingIds) {
            jobPostingRepository.findById(jobPostingId).ifPresent(posting -> {
                if (posting.isRequisitionLinked()) {
                    requisitionIdByJobPostingId.put(jobPostingId, posting.getRequisitionId());
                }
            });
        }
        return requisitionIdByJobPostingId;
    }

    // Helper methods

    private Application findApplicationById(String id) {
        return applicationRepository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Application not found: " + id));
    }

    private Applicant findApplicantById(String id) {
        return applicantRepository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Applicant not found: " + id));
    }
}
