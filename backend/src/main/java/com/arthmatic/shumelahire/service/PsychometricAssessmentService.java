package com.arthmatic.shumelahire.service;

import com.arthmatic.shumelahire.entity.Application;
import com.arthmatic.shumelahire.entity.ConsentRequest;
import com.arthmatic.shumelahire.entity.ConsentRequestStatus;
import com.arthmatic.shumelahire.entity.PipelineStage;
import com.arthmatic.shumelahire.entity.PsychometricAssessment;
import com.arthmatic.shumelahire.entity.PsychometricAssessmentStatus;
import com.arthmatic.shumelahire.repository.ApplicationDataRepository;
import com.arthmatic.shumelahire.repository.ConsentRequestDataRepository;
import com.arthmatic.shumelahire.repository.PsychometricAssessmentDataRepository;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.time.LocalDateTime;
import java.util.List;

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

    public PsychometricAssessment complete(String id, MultipartFile file, String recommendation, String actorUserId) {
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

        String key;
        try {
            key = storageService.store(file, REPORT_FOLDER + "/" + assessment.getApplication().getId());
        } catch (IOException e) {
            throw new IllegalArgumentException("Could not store the assessment report: " + e.getMessage());
        }

        assessment.setReportDocumentKey(key);
        assessment.setReportDocumentFilename(file.getOriginalFilename());
        assessment.setRecommendation(recommendation);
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
}
