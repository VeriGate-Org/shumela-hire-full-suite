package com.arthmatic.shumelahire.service;

import com.arthmatic.shumelahire.entity.Application;
import com.arthmatic.shumelahire.entity.ConsentRequest;
import com.arthmatic.shumelahire.entity.ConsentRequestStatus;
import com.arthmatic.shumelahire.entity.JobPosting;
import com.arthmatic.shumelahire.entity.PipelineStage;
import com.arthmatic.shumelahire.entity.PsychometricAssessment;
import com.arthmatic.shumelahire.entity.PsychometricAssessmentStatus;
import com.arthmatic.shumelahire.entity.Requisition;
import com.arthmatic.shumelahire.repository.ApplicationDataRepository;
import com.arthmatic.shumelahire.repository.ConsentRequestDataRepository;
import com.arthmatic.shumelahire.repository.PsychometricAssessmentDataRepository;
import com.arthmatic.shumelahire.repository.RequisitionDataRepository;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Tracks psychometric assessments against an application — register #57 follow-up. Linked to,
 * not a duplicate of, {@link ConsentRequest} (consentType {@code PSYCHOMETRIC_ASSESSMENT}):
 * scheduling refuses until that consent is signed.
 */
@Service
@Transactional
public class PsychometricAssessmentService {

    private static final Logger logger = LoggerFactory.getLogger(PsychometricAssessmentService.class);
    private static final String ENTITY_TYPE = "PSYCHOMETRIC_ASSESSMENT";
    private static final String REPORT_FOLDER = "psychometric-reports";

    @Autowired
    private PsychometricAssessmentDataRepository assessmentRepository;

    @Autowired
    private ApplicationDataRepository applicationRepository;

    @Autowired
    private ConsentRequestDataRepository consentRequestRepository;

    @Autowired
    private StorageService storageService;

    @Autowired
    private AuditLogService auditLogService;

    @Autowired
    private ApplicationLifecycleGuard applicationLifecycleGuard;

    @Autowired
    private ApplicationJobPostingResolver jobPostingResolver;

    @Autowired
    private RequisitionDataRepository requisitionRepository;

    /**
     * The pipeline-gate enforcement called from {@code ApplicationLifecycleGuard} alongside the
     * other three checks gates — register #84. Gates on {@code status == COMPLETED} only, not on
     * the content of {@code recommendation} — that field is free text with no pass/fail
     * structure, so a "must pass" reading of it would be invented, not real. If IDC wants an
     * actual pass/fail gate, that needs a structured outcome field added first (see reg-84's Open
     * Questions) — not something to approximate from free text here.
     */
    public void enforcePsychometricCompletion(Application application) {
        if (!resolveEnforcePsychometricCompletion(application)) {
            return;
        }
        boolean hasCompleted = assessmentRepository.findByApplicationIdOrderByCreatedAtDesc(application.getId())
                .stream()
                .anyMatch(a -> a.getStatus() == PsychometricAssessmentStatus.COMPLETED);
        if (!hasCompleted) {
            throw new IllegalStateException(
                    "Cannot progress — this requisition requires a completed psychometric assessment, "
                            + "and none is on file for this candidate yet.");
        }
    }

    /** Batched, for the pipeline board — mirrors the shape of the existing DOTS summary endpoint. */
    public Map<String, PsychometricSummary> summaryFor(List<String> applicationIds) {
        Map<String, PsychometricSummary> result = new HashMap<>();
        for (String applicationId : applicationIds) {
            Application application = applicationRepository.findById(applicationId).orElse(null);
            boolean required = application != null && resolveEnforcePsychometricCompletion(application);
            boolean completed = assessmentRepository.findByApplicationIdOrderByCreatedAtDesc(applicationId)
                    .stream()
                    .anyMatch(a -> a.getStatus() == PsychometricAssessmentStatus.COMPLETED);
            result.put(applicationId, new PsychometricSummary(required, completed));
        }
        return result;
    }

    private boolean resolveEnforcePsychometricCompletion(Application application) {
        JobPosting jobPosting = jobPostingResolver.resolve(application).orElse(null);
        if (jobPosting == null || jobPosting.getRequisitionId() == null) {
            return false;
        }
        return requisitionRepository.findById(jobPosting.getRequisitionId())
                .map(Requisition::getEnforcePsychometricCompletion)
                .map(Boolean.TRUE::equals)
                .orElse(false);
    }

    /** {@code required}: whether the owning requisition enforces this check. {@code completed}:
     *  whether a COMPLETED assessment is on file, regardless of what it recommends. */
    public record PsychometricSummary(boolean required, boolean completed) {
    }

    public PsychometricAssessment request(String applicationId, String consentRequestId, String actorUserId) {
        Application application = applicationRepository.findById(applicationId)
                .orElseThrow(() -> new IllegalArgumentException("Application not found: " + applicationId));

        applicationLifecycleGuard.requireStageWithin(application,
                PipelineStage.FIRST_INTERVIEW, PipelineStage.BACKGROUND_CHECK, "request a psychometric assessment");

        if (consentRequestId != null && !consentRequestId.isBlank()) {
            consentRequestRepository.findById(consentRequestId)
                    .orElseThrow(() -> new IllegalArgumentException("Consent request not found: " + consentRequestId));
        }

        PsychometricAssessment assessment = new PsychometricAssessment();
        assessment.setApplication(application);
        assessment.setConsentRequestId(consentRequestId);
        assessment.setStatus(PsychometricAssessmentStatus.PENDING_CONSENT);
        assessment.setRequestedBy(actorUserId);

        PsychometricAssessment saved = assessmentRepository.save(assessment);

        auditLogService.saveLog(actorUserId, "PSYCHOMETRIC_ASSESSMENT_REQUESTED", ENTITY_TYPE, saved.getId(),
                String.format("Psychometric assessment requested for application %s", applicationId));
        logger.info("Psychometric assessment {} requested for application {}", saved.getId(), applicationId);
        return saved;
    }

    public PsychometricAssessment schedule(String id, LocalDateTime scheduledAt, String actorUserId) {
        PsychometricAssessment assessment = assessmentRepository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Psychometric assessment not found: " + id));

        if (scheduledAt == null) {
            throw new IllegalArgumentException("A scheduled date/time is required");
        }

        String consentRequestId = assessment.getConsentRequestId();
        ConsentRequest consent = consentRequestId == null ? null
                : consentRequestRepository.findById(consentRequestId).orElse(null);
        if (consent == null || consent.getStatus() != ConsentRequestStatus.SIGNED) {
            throw new IllegalStateException(
                    "Cannot schedule — the candidate's psychometric-assessment consent has not been signed yet.");
        }

        assessment.setScheduledAt(scheduledAt);
        assessment.setStatus(PsychometricAssessmentStatus.SCHEDULED);
        PsychometricAssessment saved = assessmentRepository.save(assessment);

        auditLogService.saveLog(actorUserId, "PSYCHOMETRIC_ASSESSMENT_SCHEDULED", ENTITY_TYPE, saved.getId(),
                String.format("Scheduled for %s", scheduledAt));
        logger.info("Psychometric assessment {} scheduled for {}", saved.getId(), scheduledAt);
        return saved;
    }

    public PsychometricAssessment start(String id, String actorUserId) {
        PsychometricAssessment assessment = assessmentRepository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Psychometric assessment not found: " + id));

        if (assessment.getStatus() != PsychometricAssessmentStatus.SCHEDULED) {
            throw new IllegalStateException("Cannot start — the assessment must be scheduled first.");
        }

        assessment.setStatus(PsychometricAssessmentStatus.IN_PROGRESS);
        PsychometricAssessment saved = assessmentRepository.save(assessment);

        auditLogService.saveLog(actorUserId, "PSYCHOMETRIC_ASSESSMENT_STARTED", ENTITY_TYPE, saved.getId(),
                "Assessment marked in progress");
        logger.info("Psychometric assessment {} started", saved.getId());
        return saved;
    }

    public PsychometricAssessment complete(String id, MultipartFile file, String recommendation, Integer score,
                                            String actorUserId) {
        PsychometricAssessment assessment = assessmentRepository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Psychometric assessment not found: " + id));

        if (assessment.getStatus().isTerminal()) {
            throw new IllegalStateException("This assessment has already been completed or cancelled.");
        }
        if (file == null || file.isEmpty()) {
            throw new IllegalArgumentException("A report file is required to complete the assessment");
        }
        if (recommendation == null || recommendation.isBlank()) {
            throw new IllegalArgumentException("A recommendation is required to complete the assessment");
        }
        if (score != null && (score < 1 || score > 5)) {
            throw new IllegalArgumentException("Score must be between 1 and 5");
        }

        String key;
        try {
            key = storageService.store(file, REPORT_FOLDER + "/" + assessment.getApplication().getId());
        } catch (IOException e) {
            throw new IllegalArgumentException("Could not store the assessment report: " + e.getMessage());
        }

        assessment.setReportDocumentKey(key);
        assessment.setReportDocumentFilename(file.getOriginalFilename());
        assessment.setRecommendation(recommendation);
        assessment.setScore(score);
        assessment.setStatus(PsychometricAssessmentStatus.COMPLETED);
        assessment.setCompletedAt(LocalDateTime.now());
        assessment.setCompletedBy(actorUserId);
        PsychometricAssessment saved = assessmentRepository.save(assessment);

        auditLogService.saveLog(actorUserId, "PSYCHOMETRIC_ASSESSMENT_COMPLETED", ENTITY_TYPE, saved.getId(),
                String.format("Report filed (%s)", file.getOriginalFilename()));
        logger.info("Psychometric assessment {} completed", saved.getId());
        return saved;
    }

    public PsychometricAssessment cancel(String id, String reason, String actorUserId) {
        PsychometricAssessment assessment = assessmentRepository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Psychometric assessment not found: " + id));

        if (assessment.getStatus().isTerminal()) {
            throw new IllegalStateException("This assessment has already been completed or cancelled.");
        }

        assessment.setStatus(PsychometricAssessmentStatus.CANCELLED);
        PsychometricAssessment saved = assessmentRepository.save(assessment);

        auditLogService.saveLog(actorUserId, "PSYCHOMETRIC_ASSESSMENT_CANCELLED", ENTITY_TYPE, saved.getId(),
                reason == null || reason.isBlank() ? "No reason given" : reason);
        logger.info("Psychometric assessment {} cancelled", saved.getId());
        return saved;
    }

    public List<PsychometricAssessment> getForApplication(String applicationId) {
        return assessmentRepository.findByApplicationIdOrderByCreatedAtDesc(applicationId);
    }

    /**
     * The most recent completed assessment with a numeric score on file — register #122's
     * sign-off chain reads this as the confirming evidence alongside a preferred candidate's
     * recommendation. Empty whenever no assessment has both: a report filed with no rating, or a
     * rating with no report, is not yet a confirming result.
     */
    public Optional<PsychometricAssessment> latestCompletedScoredAssessment(String applicationId) {
        return getForApplication(applicationId).stream()
                .filter(a -> a.getStatus() == PsychometricAssessmentStatus.COMPLETED && a.getScore() != null)
                .findFirst();
    }
}
