package com.arthmatic.shumelahire.service;

import com.arthmatic.shumelahire.entity.Applicant;
import com.arthmatic.shumelahire.entity.Application;
import com.arthmatic.shumelahire.entity.ConsentRequest;
import com.arthmatic.shumelahire.entity.ConsentRequestStatus;
import com.arthmatic.shumelahire.entity.ConsentType;
import com.arthmatic.shumelahire.entity.PipelineStage;
import com.arthmatic.shumelahire.repository.ApplicationDataRepository;
import com.arthmatic.shumelahire.repository.ConsentRequestDataRepository;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Sends candidate-facing consent forms (IDC recruitment, psychometric assessment, DOTS
 * background check — see {@link ConsentType}) for e-signature via the existing
 * {@link ESignatureService}, or routes a specific request to manual/wet-signature handling.
 * Register item #57 — supersedes {@link PsychometricAssessmentConsent}.
 */
@Service
@Transactional
public class ConsentRequestService {

    private static final Logger logger = LoggerFactory.getLogger(ConsentRequestService.class);
    private static final String ENTITY_TYPE = "CONSENT_REQUEST";

    private static final String CONSENT_TITLE_SUFFIX = " - Candidate Consent Form";

    @Autowired
    private ConsentRequestDataRepository consentRequestRepository;

    @Autowired
    private ApplicationDataRepository applicationRepository;

    @Autowired
    private ESignatureService eSignatureService;

    @Autowired
    private NotificationService notificationService;

    @Autowired
    private AuditLogService auditLogService;

    @Autowired
    private ApplicationLifecycleGuard applicationLifecycleGuard;

    public ConsentRequest requestConsent(String applicationId, ConsentType consentType,
                                          String assessmentType, String requestedBy) {
        Application application = applicationRepository.findById(applicationId)
                .orElseThrow(() -> new RuntimeException("Application not found: " + applicationId));

        // IDC recruitment consent belongs near the start of the process and makes sense for as
        // long as the application is live; the other two gate a specific later check, so they're
        // scoped to the same window as the thing they gate — requestable slightly ahead of it.
        if (consentType == ConsentType.IDC_RECRUITMENT) {
            applicationLifecycleGuard.requireNotTerminal(application, "request a consent form");
        } else {
            applicationLifecycleGuard.requireStageWithin(application,
                    PipelineStage.FINAL_INTERVIEW, PipelineStage.BACKGROUND_CHECK, "request a consent form");
        }

        ConsentRequest consent = new ConsentRequest();
        consent.setApplication(application);
        consent.setConsentType(consentType);
        Applicant applicant = application.getApplicant();
        if (applicant != null) {
            consent.setCandidateName(applicant.getFullName());
            consent.setCandidateEmail(applicant.getEmail());
        }
        consent.setAssessmentType(assessmentType);
        consent.setStatus(ConsentRequestStatus.PENDING_SEND);
        consent.setRequestedBy(requestedBy);

        ConsentRequest saved = consentRequestRepository.save(consent);

        auditLogService.saveLog(requestedBy, "CONSENT_REQUESTED", ENTITY_TYPE, saved.getId(),
                String.format("Consent requested for application %s (%s)", applicationId, consentType));
        logger.info("Consent request {} created for application {} ({})", saved.getId(), applicationId, consentType);
        return saved;
    }

    public ConsentRequest flagForManualHandling(String consentRequestId, String reason, String actorId) {
        if (reason == null || reason.isBlank()) {
            throw new IllegalArgumentException("A reason is required to flag a consent request for manual handling");
        }
        ConsentRequest consent = consentRequestRepository.findById(consentRequestId)
                .orElseThrow(() -> new RuntimeException("Consent request not found: " + consentRequestId));

        if (consent.getESignatureEnvelopeId() != null) {
            throw new IllegalStateException(
                    "Consent request " + consentRequestId + " already has an e-signature envelope — void it first");
        }

        consent.setHandledManually(true);
        consent.setManualHandlingReason(reason);
        consent.setStatus(ConsentRequestStatus.AWAITING_MANUAL);

        ConsentRequest saved = consentRequestRepository.save(consent);
        auditLogService.saveLog(actorId, "CONSENT_FLAGGED_MANUAL", ENTITY_TYPE, saved.getId(),
                String.format("Consent request %s flagged for manual handling: %s", saved.getId(), reason));
        return saved;
    }

    public ConsentRequest sendForSignature(String consentRequestId, String signerEmail, String signerName,
                                            String actorId) {
        ConsentRequest consent = consentRequestRepository.findById(consentRequestId)
                .orElseThrow(() -> new RuntimeException("Consent request not found: " + consentRequestId));

        if (Boolean.TRUE.equals(consent.getHandledManually())) {
            throw new IllegalStateException(
                    "Consent request " + consentRequestId + " is flagged for manual handling and cannot be sent for e-signature");
        }

        Application application = applicationRepository.findById(consent.getApplication().getId())
                .orElseThrow(() -> new RuntimeException("Application not found: " + consent.getApplication().getId()));

        byte[] pdf = renderUnsignedConsentPdf(consent);
        String title = consent.getConsentType().getDisplayName() + CONSENT_TITLE_SUFFIX;

        String envelopeId = eSignatureService.sendDocumentForSignature(
                title, pdf, "application/pdf", signerEmail, signerName,
                "CONSENT_REQUEST", consentRequestId);

        consent.setESignatureEnvelopeId(envelopeId);
        consent.setESignatureStatus("sent");
        consent.setESignatureSentAt(LocalDateTime.now());
        consent.setESignatureSignerEmail(signerEmail);
        consent.setStatus(ConsentRequestStatus.SENT);

        ConsentRequest saved = consentRequestRepository.save(consent);

        auditLogService.saveLog(actorId, "CONSENT_SENT_FOR_SIGNATURE", ENTITY_TYPE, saved.getId(),
                String.format("Consent request %s sent for signature to %s (envelope %s)",
                        saved.getId(), signerEmail, envelopeId));

        notifyCandidateIfNeeded(saved, application);

        return saved;
    }

    public ConsentRequest recordManualCompletion(String consentRequestId, String completedBy, String note) {
        ConsentRequest consent = consentRequestRepository.findById(consentRequestId)
                .orElseThrow(() -> new RuntimeException("Consent request not found: " + consentRequestId));

        if (!Boolean.TRUE.equals(consent.getHandledManually())) {
            throw new IllegalStateException(
                    "Consent request " + consentRequestId + " is not flagged for manual handling");
        }

        consent.setStatus(ConsentRequestStatus.MANUALLY_COMPLETED);
        consent.setManuallyCompletedBy(completedBy);
        consent.setManuallyCompletedAt(LocalDateTime.now());
        consent.setManualCompletionNote(note);

        ConsentRequest saved = consentRequestRepository.save(consent);
        auditLogService.saveLog(completedBy, "CONSENT_MANUALLY_COMPLETED", ENTITY_TYPE, saved.getId(),
                String.format("Consent request %s marked manually completed", saved.getId()));
        return saved;
    }

    @Transactional(readOnly = true)
    public Optional<ConsentRequest> findById(String id) {
        return consentRequestRepository.findById(id);
    }

    @Transactional(readOnly = true)
    public List<ConsentRequest> getConsentsForApplication(String applicationId) {
        return consentRequestRepository.findByApplicationIdOrderByCreatedAtDesc(applicationId);
    }

    @Transactional(readOnly = true)
    public List<ConsentRequest> getPendingManualCompletions() {
        return consentRequestRepository.findByHandledManuallyTrueAndStatus(ConsentRequestStatus.AWAITING_MANUAL);
    }

    private void notifyCandidateIfNeeded(ConsentRequest consent, Application application) {
        try {
            notificationService.notifyConsentFormSent(consent, application);
        } catch (RuntimeException e) {
            // Informational only — the provider already emails the signer directly, so a
            // failure here should never block the send that already succeeded.
            logger.warn("Failed to send informational consent notification for request {}: {}",
                    consent.getId(), e.getMessage());
        }
    }

    private byte[] renderUnsignedConsentPdf(ConsentRequest consent) {
        List<String> body = new ArrayList<>();
        body.add("Candidate: " + text(consent.getCandidateName()));
        body.add("Consent type: " + text(consent.getConsentType().getDisplayName()));
        if (consent.getAssessmentType() != null && !consent.getAssessmentType().isBlank()) {
            body.add("Assessment: " + text(consent.getAssessmentType()));
        }
        body.add("");
        for (String line : wordingFor(consent.getConsentType())) {
            body.add(line);
        }

        try (PDDocument pdf = new PDDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            PDPage page = new PDPage(PDRectangle.A4);
            pdf.addPage(page);

            PDType1Font bold = new PDType1Font(Standard14Fonts.FontName.HELVETICA_BOLD);
            PDType1Font regular = new PDType1Font(Standard14Fonts.FontName.HELVETICA);

            float margin = 60f;
            float y = page.getMediaBox().getHeight() - margin;

            try (PDPageContentStream cs = new PDPageContentStream(pdf, page)) {
                y = line(cs, bold, 18, margin, y, consent.getConsentType().getDisplayName());
                y -= 14;

                for (String entry : body) {
                    if (entry.isEmpty()) {
                        y -= 12;
                        continue;
                    }
                    y = line(cs, regular, 11, margin, y, entry);
                }

                y -= 24;
                line(cs, regular, 11, margin, y, "Signature: ______________________________");
            }

            pdf.save(out);
            return out.toByteArray();
        } catch (IOException e) {
            logger.error("Failed to render unsigned consent PDF for request {}: {}", consent.getId(), e.getMessage());
            throw new RuntimeException("Failed to render consent document", e);
        }
    }

    private List<String> wordingFor(ConsentType type) {
        return switch (type) {
            case IDC_RECRUITMENT -> List.of(
                    "I consent to IDC and its appointed service providers processing my personal",
                    "information for the purposes of this recruitment process, in line with POPIA.");
            case PSYCHOMETRIC_ASSESSMENT -> List.of(
                    "I consent to undergoing a psychometric assessment as part of this recruitment",
                    "process, and to my results being shared with IDC's talent acquisition team.");
            case DOTS_BACKGROUND_CHECK -> List.of(
                    "I consent to IDC's appointed verification provider conducting background and",
                    "qualification checks on my behalf as part of this recruitment process.");
        };
    }

    private float line(PDPageContentStream cs, PDType1Font font, float size,
                        float x, float y, String value) throws IOException {
        cs.beginText();
        cs.setFont(font, size);
        cs.newLineAtOffset(x, y);
        cs.showText(value);
        cs.endText();
        return y - (size + 8);
    }

    /** PDFBox's Standard 14 fonts encode WinAnsi only; fall back to ASCII for stray glyphs. */
    private String text(Object value) {
        if (value == null) return "-";
        String s = String.valueOf(value);
        return s.replaceAll("[^\\x20-\\x7E]", " ").trim();
    }
}
