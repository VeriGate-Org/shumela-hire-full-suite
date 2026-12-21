package com.arthmatic.shumelahire.service;

import com.arthmatic.shumelahire.entity.Application;
import com.arthmatic.shumelahire.entity.BackgroundCheck;
import com.arthmatic.shumelahire.entity.BackgroundCheckResult;
import com.arthmatic.shumelahire.entity.BackgroundCheckStatus;
import com.arthmatic.shumelahire.entity.InterviewStatus;
import com.arthmatic.shumelahire.entity.JobPosting;
import com.arthmatic.shumelahire.entity.PipelineStage;
import com.arthmatic.shumelahire.entity.ShortlistApprovalStatus;
import com.arthmatic.shumelahire.entity.ShortlistScore;
import com.arthmatic.shumelahire.repository.BackgroundCheckDataRepository;
import com.arthmatic.shumelahire.repository.InterviewDataRepository;
import com.arthmatic.shumelahire.repository.ShortlistScoreDataRepository;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;

import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * The single place every stage- or status-sensitive action/transition in this codebase should
 * check its precondition — built after an audit found the same shape of gap repeated across seven
 * independent action services, plus a more serious one: a second, equally-reachable write path
 * for moving an application's stage (the application record page's status buttons) that never
 * called the background-check completion gate at all, unlike the pipeline board's own move
 * endpoint. See the approved design — every refusal here is an {@code IllegalStateException},
 * caught globally as a clean 400, the same convention already used by the consent and ID-number
 * gates elsewhere in this codebase.
 */
@Service
public class ApplicationLifecycleGuard {

    private static final Set<PipelineStage> INTERVIEW_STAGES = EnumSet.of(
            PipelineStage.FIRST_INTERVIEW,
            PipelineStage.TECHNICAL_ASSESSMENT,
            PipelineStage.SECOND_INTERVIEW,
            PipelineStage.PANEL_INTERVIEW,
            PipelineStage.MANAGER_INTERVIEW,
            PipelineStage.FINAL_INTERVIEW);

    @Autowired
    private InterviewDataRepository interviewRepository;

    /** Read directly, not through {@code ShortlistingService} — that service itself calls
     *  {@link #requireNotTerminal}, and the two beans depending on each other is a circular
     *  reference Spring Boot 3 refuses to wire (every endpoint 500s on boot, not just the
     *  shortlist ones, since the whole context fails to start). */
    @Autowired
    private ShortlistScoreDataRepository shortlistScoreRepository;

    @Autowired
    private ApplicationJobPostingResolver jobPostingResolver;

    @Autowired
    private BackgroundCheckDataRepository backgroundCheckRepository;

    /** Absent exactly when no provider is configured (register #58's {@code @ConditionalOnProperty})
     *  — see {@link #enforceBackgroundCheckCompletion}, which falls back to the same check this
     *  codebase already ran standalone before this guard existed.
     *
     *  <p>{@code @Lazy}: the one implementation, {@code DotsAfricaService}, itself depends on this
     *  guard (to gate its own {@code initiateCheck}) — an un-lazy reference here is a second
     *  construction-time cycle on top of the one already found with {@code ShortlistingService},
     *  and Spring Boot 3 refuses both the same way (whole app fails to boot). Lazy defers the
     *  actual lookup to first use, well after both beans have finished constructing. */
    @Autowired(required = false)
    @Lazy
    private BackgroundCheckService backgroundCheckService;

    /** Independent gate from the DOTS one above — IDC does not use DOTS's own REFERENCE_CHECK
     *  type at all (register #82), so this enforces in-house reference-check completion on its
     *  own terms, called alongside (never instead of) {@link #enforceBackgroundCheckCompletion}. */
    @Autowired
    private ReferenceCheckService referenceCheckService;

    /** Register #84, same independence as {@code referenceCheckService} above — gates on a
     *  completed psychometric assessment, called alongside the other three checks gates.
     *
     *  <p>{@code @Lazy}: {@code PsychometricAssessmentService} itself depends on this guard (to
     *  gate {@code request()}/{@code schedule()}), the same construction-time cycle
     *  {@code backgroundCheckService} above already has to work around. */
    @Autowired
    @Lazy
    private PsychometricAssessmentService psychometricAssessmentService;

    /** Register #84, same independence as the others — gates on a clear, recorded
     *  delinquent-register check.
     *
     *  <p>{@code @Lazy}: {@code DelinquentRegisterService} itself depends on this guard (to gate
     *  {@code check()}), the same cycle as {@code backgroundCheckService} and
     *  {@code psychometricAssessmentService} above. */
    @Autowired
    @Lazy
    private DelinquentRegisterService delinquentRegisterService;

    private final ObjectMapper objectMapper = new ObjectMapper();

    public void requireNotTerminal(Application application, String action) {
        PipelineStage stage = application.getPipelineStage();
        if (stage != null && stage.isTerminal()) {
            throw new IllegalStateException(
                    "Cannot " + action + " — this application has already reached a terminal stage ("
                            + stage.getDisplayName() + ").");
        }
    }

    public void requireStageWithin(Application application, PipelineStage min, PipelineStage max, String action) {
        requireNotTerminal(application, action);
        if (!canTransitionWithin(application, min, max)) {
            PipelineStage stage = application.getPipelineStage();
            throw new IllegalStateException(
                    "Cannot " + action + " while the application is at "
                            + (stage != null ? stage.getDisplayName() : "no stage")
                            + " — this is only available between " + min.getDisplayName()
                            + " and " + max.getDisplayName() + ".");
        }
    }

    /**
     * The non-throwing half of {@link #requireStageWithin} — for a screen deciding whether to
     * offer a control at all, not refusing one already clicked. Kept as one rule rather than two:
     * an action-eligibility button that re-implemented this range check independently is exactly
     * how the "Create Offer" button on the application record page came to render at every stage,
     * including stages the write path itself already refused.
     */
    public boolean canTransitionWithin(Application application, PipelineStage min, PipelineStage max) {
        PipelineStage stage = application.getPipelineStage();
        if (stage == null || stage.isTerminal()) {
            return false;
        }
        return stage.getOrder() >= min.getOrder() && stage.getOrder() <= max.getOrder();
    }

    /**
     * The fix for the dual-write-path gap: called identically from both
     * {@code PipelineService.moveApplicationToStage} and {@code ApplicationService.updateApplicationStatus}
     * so a stage move is held to the same preconditions regardless of which endpoint made it.
     * {@code fromStage}/{@code toStage} are taken explicitly rather than read off the (possibly
     * already-mutated) entity, so callers control exactly what is being compared.
     */
    public void requireTransitionPreconditions(Application application, PipelineStage fromStage, PipelineStage toStage) {
        if (fromStage == null || toStage == null) {
            return;
        }

        boolean enteringInterview = INTERVIEW_STAGES.contains(toStage) && !INTERVIEW_STAGES.contains(fromStage);
        if (enteringInterview && !isApprovedShortlist(application)) {
            throw new IllegalStateException(
                    "Cannot move to " + toStage.getDisplayName()
                            + " — this candidate has not been shortlisted and approved yet.");
        }

        // Rejecting/withdrawing out of an interview stage must never be blocked by a missing
        // interview outcome — stopping a process is always allowed, regardless of stage.
        boolean leavingInterview = INTERVIEW_STAGES.contains(fromStage)
                && !INTERVIEW_STAGES.contains(toStage) && !toStage.isTerminal();
        if (leavingInterview && !hasCompletedInterview(application)) {
            throw new IllegalStateException(
                    "Cannot move to " + toStage.getDisplayName()
                            + " — no interview has been completed for this candidate yet.");
        }

        if (PipelineStage.requiresCompletedChecks(fromStage, toStage)) {
            // Both fire together, unconditionally — never "whichever stage is nominally being
            // left" — because a move can skip both REFERENCE_CHECK and BACKGROUND_CHECK in one
            // transition (PipelineStage.canProgressTo allows skipping up to two stages), and a
            // requisition can require either control, both, or neither independently of the other.
            // Register #84 extends this to all four checks gates — same reasoning, all fire
            // together, unconditionally.
            enforceBackgroundCheckCompletion(application);
            referenceCheckService.enforceReferenceCheckCompletion(application);
            psychometricAssessmentService.enforcePsychometricCompletion(application);
            delinquentRegisterService.enforceDelinquentCheckCompletion(application);
        }
    }

    /**
     * Shortlisted is not enough on its own: a shortlist set by anyone other than a Hiring Manager
     * (or Admin) needs the Hiring Manager's own sign-off before the candidate can enter an
     * interview stage — see {@code ShortlistingService}'s decision-time rule, which is what sets
     * {@link ShortlistApprovalStatus#APPROVED} immediately when the Hiring Manager makes the call
     * themselves, and {@code PENDING_APPROVAL} otherwise.
     */
    private boolean isApprovedShortlist(Application application) {
        return shortlistScoreRepository.findByApplicationId(application.getId())
                .filter(score -> Boolean.TRUE.equals(score.getIsShortlisted()))
                .map(score -> score.getApprovalStatus() == ShortlistApprovalStatus.APPROVED)
                .orElse(false);
    }

    private boolean hasCompletedInterview(Application application) {
        return interviewRepository.findByApplicationId(application.getId()).stream()
                .anyMatch(i -> i.getStatus() == InterviewStatus.COMPLETED);
    }

    /**
     * Verbatim fallback previously private to {@code PipelineService} — moved here so
     * {@code ApplicationService}'s write path gets the identical check instead of none at all.
     */
    private void enforceBackgroundCheckCompletion(Application application) {
        if (backgroundCheckService != null) {
            backgroundCheckService.enforceBackgroundCheckCompletion(application);
            return;
        }

        // Resolve rather than read the relation directly: on DynamoDB (the serverless/production
        // backend) toEntity() never hydrates jobPosting, so this method used to return early every
        // time and the gate never fired on any candidate. See ApplicationJobPostingResolver.
        JobPosting jobPosting = jobPostingResolver.resolve(application).orElse(null);
        if (jobPosting == null || !Boolean.TRUE.equals(jobPosting.getEnforceCheckCompletion())) {
            return;
        }

        String requiredCheckTypesJson = jobPosting.getRequiredCheckTypes();
        if (requiredCheckTypesJson == null || requiredCheckTypesJson.isBlank()) {
            return;
        }

        List<String> requiredTypes;
        try {
            requiredTypes = objectMapper.readValue(requiredCheckTypesJson,
                    objectMapper.getTypeFactory().constructCollectionType(List.class, String.class));
        } catch (JsonProcessingException e) {
            return;
        }

        if (requiredTypes.isEmpty()) {
            return;
        }

        List<BackgroundCheck> checks = backgroundCheckRepository
                .findByApplicationIdOrderByCreatedAtDesc(application.getId());

        Set<String> completedClearTypes = new HashSet<>();
        for (BackgroundCheck check : checks) {
            if (check.getStatus() == BackgroundCheckStatus.COMPLETED
                    && check.getOverallResult() == BackgroundCheckResult.CLEAR) {
                try {
                    List<String> checkTypes = objectMapper.readValue(
                            check.getCheckTypes() != null ? check.getCheckTypes() : "[]",
                            objectMapper.getTypeFactory().constructCollectionType(List.class, String.class));
                    completedClearTypes.addAll(checkTypes);
                } catch (JsonProcessingException e) {
                    // skip malformed entries
                }
            }
        }

        List<String> missing = requiredTypes.stream()
                .filter(t -> !completedClearTypes.contains(t))
                .toList();

        if (!missing.isEmpty()) {
            throw new IllegalStateException(
                    "Cannot progress past Background Check stage. The following required verification checks " +
                    "are not completed with CLEAR result: " + String.join(", ", missing));
        }
    }
}
