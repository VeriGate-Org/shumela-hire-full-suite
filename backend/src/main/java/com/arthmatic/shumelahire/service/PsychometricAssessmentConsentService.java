package com.arthmatic.shumelahire.service;

import com.arthmatic.shumelahire.entity.Application;
import com.arthmatic.shumelahire.entity.Applicant;
import com.arthmatic.shumelahire.entity.PsychometricAssessmentConsent;
import com.arthmatic.shumelahire.entity.PsychometricConsentStatus;
import com.arthmatic.shumelahire.repository.ApplicationDataRepository;
import com.arthmatic.shumelahire.repository.PsychometricAssessmentConsentDataRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;

/**
 * Captures consent for a psychometric assessment ahead of running one — deliberately only the
 * consent piece. No SHL/partner integration exists behind this: which partner, and how deep the
 * integration should go, is still an open question for IDC (register item #30).
 *
 * @deprecated Superseded by {@link ConsentRequestService} (register item #57). Retained so
 * existing tests don't break; do not add new callers.
 */
@Deprecated
@Service
@Transactional
public class PsychometricAssessmentConsentService {

    private static final Logger logger = LoggerFactory.getLogger(PsychometricAssessmentConsentService.class);
    private static final String ENTITY_TYPE = "PSYCHOMETRIC_CONSENT";

    @Autowired
    private PsychometricAssessmentConsentDataRepository consentRepository;

    @Autowired
    private ApplicationDataRepository applicationRepository;

    @Autowired
    private AuditLogService auditLogService;

    public PsychometricAssessmentConsent requestConsent(String applicationId, String assessmentType, String requestedBy) {
        Application application = applicationRepository.findById(applicationId)
                .orElseThrow(() -> new RuntimeException("Application not found: " + applicationId));

        PsychometricAssessmentConsent consent = new PsychometricAssessmentConsent();
        consent.setApplication(application);
        Applicant applicant = application.getApplicant();
        if (applicant != null) {
            consent.setCandidateName(applicant.getFullName());
            consent.setCandidateEmail(applicant.getEmail());
        }
        consent.setAssessmentType(assessmentType);
        consent.setStatus(PsychometricConsentStatus.PENDING_CONSENT);
        consent.setRequestedBy(requestedBy);

        PsychometricAssessmentConsent saved = consentRepository.save(consent);

        auditLogService.saveLog(requestedBy, "PSYCHOMETRIC_CONSENT_REQUESTED", ENTITY_TYPE, saved.getId(),
                String.format("Psychometric assessment consent requested for application %s (%s)",
                        applicationId, assessmentType));
        logger.info("Psychometric assessment consent {} requested for application {}", saved.getId(), applicationId);
        return saved;
    }

    public PsychometricAssessmentConsent recordConsent(String id, boolean obtained) {
        PsychometricAssessmentConsent consent = consentRepository.findById(id)
                .orElseThrow(() -> new RuntimeException("Consent record not found: " + id));

        consent.setConsentObtained(obtained);
        consent.setConsentObtainedAt(LocalDateTime.now());
        consent.setStatus(obtained ? PsychometricConsentStatus.CONSENT_OBTAINED : PsychometricConsentStatus.CONSENT_DECLINED);

        PsychometricAssessmentConsent saved = consentRepository.save(consent);

        auditLogService.saveLog("SYSTEM", "PSYCHOMETRIC_CONSENT_RECORDED", ENTITY_TYPE, saved.getId(),
                String.format("Psychometric assessment consent %s for %s", obtained ? "obtained" : "declined",
                        consent.getCandidateName() != null ? consent.getCandidateName() : "candidate"));
        return saved;
    }

    @Transactional(readOnly = true)
    public List<PsychometricAssessmentConsent> getConsentsForApplication(String applicationId) {
        return consentRepository.findByApplicationIdOrderByCreatedAtDesc(applicationId);
    }
}
