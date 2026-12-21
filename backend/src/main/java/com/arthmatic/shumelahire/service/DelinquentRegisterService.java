package com.arthmatic.shumelahire.service;

import com.arthmatic.shumelahire.dto.DelinquentRegisterCheckResult;
import com.arthmatic.shumelahire.dto.DocumentResponse;
import com.arthmatic.shumelahire.entity.Applicant;
import com.arthmatic.shumelahire.entity.Application;
import com.arthmatic.shumelahire.entity.DelinquentRegisterCheckRecord;
import com.arthmatic.shumelahire.entity.DelinquentRegisterEntry;
import com.arthmatic.shumelahire.entity.Document;
import com.arthmatic.shumelahire.entity.JobPosting;
import com.arthmatic.shumelahire.entity.PipelineStage;
import com.arthmatic.shumelahire.entity.Requisition;
import com.arthmatic.shumelahire.repository.ApplicantDataRepository;
import com.arthmatic.shumelahire.repository.ApplicationDataRepository;
import com.arthmatic.shumelahire.repository.DelinquentRegisterCheckRecordDataRepository;
import com.arthmatic.shumelahire.repository.DelinquentRegisterDataRepository;
import com.arthmatic.shumelahire.repository.DocumentDataRepository;
import com.arthmatic.shumelahire.repository.RequisitionDataRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Register #17 — IDC's internal fraud/non-delivery register (held by Corporate Secretariat),
 * checked by candidate ID number. Deliberately its own small service rather than a second
 * {@link BackgroundCheckService} implementation: that abstraction is shaped for polling an
 * external REST provider (webhooks, PDF reports, cancellable async checks) and only ever wires
 * one implementation at a time, neither of which fits a local, synchronous register lookup IDC
 * will want to run alongside Dots Africa, not instead of it.
 */
@Service
@Transactional
public class DelinquentRegisterService {

    private static final Logger logger = LoggerFactory.getLogger(DelinquentRegisterService.class);

    private final DelinquentRegisterDataRepository registerRepository;
    private final DocumentDataRepository documentRepository;
    private final ApplicationDataRepository applicationRepository;
    private final ApplicantDataRepository applicantRepository;
    private final DelinquentRegisterFileParser parser;
    private final AuditLogService auditLogService;
    private final ApplicationLifecycleGuard applicationLifecycleGuard;
    private final DelinquentRegisterCheckRecordDataRepository checkRecordRepository;
    private final ApplicationJobPostingResolver jobPostingResolver;
    private final RequisitionDataRepository requisitionRepository;

    public DelinquentRegisterService(DelinquentRegisterDataRepository registerRepository,
                                      DocumentDataRepository documentRepository,
                                      ApplicationDataRepository applicationRepository,
                                      ApplicantDataRepository applicantRepository,
                                      DelinquentRegisterFileParser parser,
                                      AuditLogService auditLogService,
                                      ApplicationLifecycleGuard applicationLifecycleGuard,
                                      DelinquentRegisterCheckRecordDataRepository checkRecordRepository,
                                      ApplicationJobPostingResolver jobPostingResolver,
                                      RequisitionDataRepository requisitionRepository) {
        this.registerRepository = registerRepository;
        this.documentRepository = documentRepository;
        this.applicationRepository = applicationRepository;
        this.applicantRepository = applicantRepository;
        this.parser = parser;
        this.auditLogService = auditLogService;
        this.applicationLifecycleGuard = applicationLifecycleGuard;
        this.checkRecordRepository = checkRecordRepository;
        this.jobPostingResolver = jobPostingResolver;
        this.requisitionRepository = requisitionRepository;
    }

    /**
     * Replaces the entire register with what the uploaded file contains — not a merge. An entry
     * that CompSec has cleared (removed from their source file) must actually disappear from
     * ours, not accumulate forever as a stale, no-longer-true flag.
     */
    public List<DelinquentRegisterEntry> replaceRegister(MultipartFile file, String actorUserId) throws IOException {
        List<DelinquentRegisterEntry> parsed = parser.parse(file);

        List<DelinquentRegisterEntry> existing = registerRepository.findAll();
        for (DelinquentRegisterEntry entry : existing) {
            registerRepository.deleteById(entry.getId());
        }

        List<DelinquentRegisterEntry> saved = registerRepository.saveAll(parsed);

        auditLogService.saveLog(actorUserId, "DELINQUENT_REGISTER_UPLOADED", "DELINQUENT_REGISTER",
                "register", String.format("Replaced register with %d entries (was %d)",
                        saved.size(), existing.size()));

        logger.info("Delinquent register replaced: {} entries (was {})", saved.size(), existing.size());
        return saved;
    }

    /**
     * Checks a candidate against the register. The ID number is never supplied by the caller —
     * it is resolved from the candidate's own stored profile ({@code Applicant.idPassportNumber})
     * and never shown or typed anywhere in the UI. Audits either outcome — a clear result is as
     * auditable an event as a flagged one, since it is still evidence the check was run.
     *
     * <p>On a match, the response carries the candidate's ID document only, never the CV or any
     * other attachment — the concrete near-miss IDC described this item exists to prevent.
     */
    public DelinquentRegisterCheckResult check(String applicationId, String actorUserId) {
        Application application = applicationRepository.findById(applicationId)
                .orElseThrow(() -> new IllegalArgumentException("Application not found: " + applicationId));

        applicationLifecycleGuard.requireStageWithin(application,
                PipelineStage.FINAL_INTERVIEW, PipelineStage.BACKGROUND_CHECK, "run a delinquent-register check");

        String idNumber = resolveIdNumber(application);

        Optional<DelinquentRegisterEntry> match = registerRepository.findByIdNumber(idNumber);

        DelinquentRegisterCheckResult result;
        if (match.isPresent()) {
            DocumentResponse idDocument = findIdDocument(applicationId);
            result = DelinquentRegisterCheckResult.match(match.get(), idDocument);
        } else {
            result = DelinquentRegisterCheckResult.clear(idNumber);
        }

        auditLogService.saveLog(actorUserId, "DELINQUENT_REGISTER_CHECKED", "DELINQUENT_CHECK",
                applicationId, String.format("ID %s checked for application %s: %s",
                        idNumber, applicationId, result.isMatched() ? "MATCH" : "clear"));

        // Register #84 — previously nothing was persisted at all, so there was no way to ask
        // "was this application ever checked, and did it come back clear" after the fact. One
        // append-only row per run, same reasoning ReferenceCheck already applies.
        DelinquentRegisterCheckRecord record = new DelinquentRegisterCheckRecord();
        record.setApplication(application);
        record.setMatched(result.isMatched());
        record.setMatchedName(result.getMatchedName());
        record.setMatchedCategory(result.getMatchedCategory());
        record.setMatchedReason(result.getMatchedReason());
        record.setCheckedByUserId(actorUserId);
        checkRecordRepository.save(record);

        return result;
    }

    /**
     * The pipeline-gate enforcement called from {@code ApplicationLifecycleGuard} alongside the
     * other three checks gates — register #84. Resolves the owning requisition's
     * {@code enforceDelinquentCheckCompletion}; when {@code true}, requires a check to have been
     * run at all. <strong>A matched result blocks regardless of the toggle</strong> — mirroring
     * {@code DotsAfricaService}'s existing {@code hasAdverse} behaviour, since an actual adverse
     * finding must never be silently ignorable just because the requisition didn't formally
     * require the check to be run.
     */
    public void enforceDelinquentCheckCompletion(Application application) {
        Optional<DelinquentRegisterCheckRecord> latest =
                checkRecordRepository.findLatestByApplicationId(application.getId());

        if (latest.isPresent() && latest.get().isMatched()) {
            throw new IllegalStateException(
                    "Cannot progress — the delinquent-register check for this candidate returned a match. "
                            + "This must be reviewed before the application can proceed.");
        }

        if (!resolveEnforceDelinquentCheckCompletion(application)) {
            return;
        }

        if (latest.isEmpty()) {
            throw new IllegalStateException(
                    "Cannot progress — this requisition requires a delinquent-register check, "
                            + "and none has been run yet for this candidate.");
        }
    }

    /** Batched, for the pipeline board — mirrors the shape of the existing DOTS summary endpoint
     *  so the board does not pay an N+1 fetching this per card. */
    public Map<String, DelinquentCheckSummary> summaryFor(List<String> applicationIds) {
        Map<String, DelinquentCheckSummary> result = new HashMap<>();
        for (String applicationId : applicationIds) {
            Application application = applicationRepository.findById(applicationId).orElse(null);
            boolean required = application != null && resolveEnforceDelinquentCheckCompletion(application);
            Optional<DelinquentRegisterCheckRecord> latest =
                    checkRecordRepository.findLatestByApplicationId(applicationId);
            result.put(applicationId, new DelinquentCheckSummary(
                    required, latest.isPresent(), latest.map(DelinquentRegisterCheckRecord::isMatched).orElse(false)));
        }
        return result;
    }

    private boolean resolveEnforceDelinquentCheckCompletion(Application application) {
        JobPosting jobPosting = jobPostingResolver.resolve(application).orElse(null);
        if (jobPosting == null || jobPosting.getRequisitionId() == null) {
            return false;
        }
        return requisitionRepository.findById(jobPosting.getRequisitionId())
                .map(Requisition::getEnforceDelinquentCheckCompletion)
                .map(Boolean.TRUE::equals)
                .orElse(false);
    }

    /** {@code required}: whether the owning requisition enforces this check. {@code checked}:
     *  whether any check has ever been run for the application. {@code matched}: the latest run's
     *  outcome, meaningless when {@code checked} is false. */
    public record DelinquentCheckSummary(boolean required, boolean checked, boolean matched) {
    }

    /**
     * The candidate's own ID/passport number, resolved from their stored profile
     * ({@code Applicant.idPassportNumber}, captured at registration time) rather than ever being
     * typed or shown in the UI. Refuses outright when nothing is on file — there is no fallback
     * manual-entry path, by design: an unmasked ID number must never be a thing staff see or type.
     */
    private String resolveIdNumber(Application application) {
        String idNumber = application.getApplicant() == null || application.getApplicant().getId() == null
                ? null
                : applicantRepository.findById(application.getApplicant().getId())
                        .map(Applicant::getIdPassportNumber)
                        .orElse(null);
        if (idNumber == null || idNumber.isBlank()) {
            throw new IllegalArgumentException(
                    "No ID number on file for this candidate — ask them to update their profile "
                            + "before a check can be run.");
        }
        return idNumber;
    }

    private DocumentResponse findIdDocument(String applicationId) {
        if (applicationId == null) {
            return null;
        }
        return documentRepository.findByApplicationId(applicationId).stream()
                .filter(Document::isIdDocument)
                .findFirst()
                .map(DocumentResponse::fromEntity)
                .orElse(null);
    }
}
