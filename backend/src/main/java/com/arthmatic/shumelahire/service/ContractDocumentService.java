package com.arthmatic.shumelahire.service;

import com.arthmatic.shumelahire.config.tenant.TenantContext;
import com.arthmatic.shumelahire.entity.Applicant;
import com.arthmatic.shumelahire.entity.Application;
import com.arthmatic.shumelahire.entity.ContractClause;
import com.arthmatic.shumelahire.entity.ContractDocumentKind;
import com.arthmatic.shumelahire.entity.ContractTemplate;
import com.arthmatic.shumelahire.entity.JobPosting;
import com.arthmatic.shumelahire.entity.JobProfileVersion;
import com.arthmatic.shumelahire.entity.Offer;
import com.arthmatic.shumelahire.entity.OfferType;
import com.arthmatic.shumelahire.entity.Requisition;
import com.arthmatic.shumelahire.entity.Tenant;
import com.arthmatic.shumelahire.repository.ApplicantDataRepository;
import com.arthmatic.shumelahire.repository.ApplicationDataRepository;
import com.arthmatic.shumelahire.repository.ContractTemplateDataRepository;
import com.arthmatic.shumelahire.repository.JobPostingDataRepository;
import com.arthmatic.shumelahire.repository.JobProfileVersionDataRepository;
import com.arthmatic.shumelahire.repository.RequisitionDataRepository;
import com.arthmatic.shumelahire.repository.TenantDataRepository;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * Renders the real document an offer is sent for signature with — the letter plus the full
 * agreement, merged from {@link Offer}/{@link Applicant}/{@code Tenant.settings} and, where the
 * chain resolves, the linked {@link JobProfileVersion} — replacing the 5-field HTML stub
 * previously duplicated in {@code KofaxSignDocService}/{@code DocuSignService}.
 *
 * <p>{@link #previewOfferPackage} and {@link #renderOfferPackage} call the same render path on
 * purpose — "preview" and "what actually gets sent" must never drift into two code paths.
 */
@Service
public class ContractDocumentService {

    private static final Logger logger = LoggerFactory.getLogger(ContractDocumentService.class);

    private static final String ASR_CLAUSE_CONDITION = "ASR_CLAUSE";
    private static final String POPIA_NOTICE = "This document contains personal information processed in "
            + "accordance with the Protection of Personal Information Act (POPIA). Distribution is restricted "
            + "to authorised personnel only.";
    private static final DateTimeFormatter LONG_DATE = DateTimeFormatter.ofPattern("dd MMMM yyyy", Locale.ENGLISH);

    private static final String DEFAULT_SIGNATORY_NAME = "Patience Mushungwa";
    private static final String DEFAULT_SIGNATORY_TITLE = "Divisional Executive: Human Capital";

    @Autowired
    private ContractTemplateDataRepository contractTemplateRepository;

    @Autowired
    private ApplicantDataRepository applicantRepository;

    @Autowired
    private ApplicationDataRepository applicationRepository;

    @Autowired
    private JobPostingDataRepository jobPostingRepository;

    @Autowired
    private RequisitionDataRepository requisitionRepository;

    @Autowired
    private JobProfileVersionDataRepository jobProfileVersionRepository;

    @Autowired
    private TenantDataRepository tenantRepository;

    private final ObjectMapper objectMapper = new ObjectMapper();

    /** What actually gets sent for signature. */
    public byte[] renderOfferPackage(Offer offer) throws IOException {
        return render(offer, null, null);
    }

    /** The same render, for staff to review before {@code sendForSignature} fires. */
    public byte[] previewOfferPackage(Offer offer) throws IOException {
        return render(offer, null, null);
    }

    /**
     * The same render, with one document kind's clauses substituted for an in-progress, unsaved
     * draft — the contract-template editor's "preview before activating" action. Every other
     * input (merge fields, annexure, signatory) still resolves from the real {@code offer}
     * exactly as {@link #renderOfferPackage} would, so the draft is shown next to the *other*
     * document kind's genuinely active clauses, not a fabricated pair.
     */
    public byte[] previewDraft(Offer offer, ContractDocumentKind draftKind, List<ContractClause> draftClauses)
            throws IOException {
        return render(offer, draftKind, draftClauses);
    }

    private byte[] render(Offer offer, ContractDocumentKind overrideKind, List<ContractClause> overrideClauses)
            throws IOException {
        DocumentKindPair pair = resolveDocumentKindPair(offer.getOfferType());

        ContractTemplate letterTemplate = pair.letterKind() == overrideKind
                ? draftTemplate(pair.letterKind(), overrideClauses)
                : activeTemplate(pair.letterKind());
        ContractTemplate contractTemplate = pair.contractKind() == overrideKind
                ? draftTemplate(pair.contractKind(), overrideClauses)
                : activeTemplate(pair.contractKind());

        Applicant applicant = resolveApplicant(offer);
        Map<String, String> fields = buildMergeFields(offer, applicant);
        SignatoryInfo signatory = resolveSignatory();

        try (PDDocument document = new PDDocument()) {
            ContractPdfRenderer renderer = new ContractPdfRenderer(document);

            renderLetter(renderer, letterTemplate, offer, applicant, fields, signatory);
            renderer.startNewPage();
            renderAgreement(renderer, contractTemplate, offer, fields, signatory, applicant);

            if (pair.contractKind() == ContractDocumentKind.PERMANENT_CONTRACT) {
                renderer.annexureRoleProfile(resolveRoleProfile(offer).orElse(null));
            }

            renderer.finish(POPIA_NOTICE);

            ByteArrayOutputStream out = new ByteArrayOutputStream();
            document.save(out);
            return out.toByteArray();
        }
    }

    private void renderLetter(ContractPdfRenderer renderer, ContractTemplate letterTemplate, Offer offer,
                               Applicant applicant, Map<String, String> fields, SignatoryInfo signatory)
            throws IOException {
        renderer.sectionHeading("CONFIDENTIAL");
        renderer.paragraph(LocalDate.now().format(LONG_DATE));
        renderer.gap(12);
        renderer.paragraph(applicant.getFullName());
        if (applicant.getAddress() != null && !applicant.getAddress().isBlank()) {
            renderer.paragraph(applicant.getAddress());
        }
        renderer.gap(12);
        renderer.paragraph("Dear " + lastNameOrFullName(applicant));
        renderer.gap(10);

        for (ContractClause clause : letterTemplate.getClauses()) {
            if (!clauseApplies(clause, offer)) continue;
            renderer.clauseHeading(clause);
            renderer.clauseBody(clause, ContractPdfRenderer.merge(clause.getBodyTemplate(), fields));
        }

        renderer.gap(20);
        renderer.paragraph("Yours faithfully,");
        renderer.gap(24);
        renderer.paragraph(signatory.name().toUpperCase(Locale.ROOT));
        renderer.paragraph(signatory.title().toUpperCase(Locale.ROOT));
    }

    private void renderAgreement(ContractPdfRenderer renderer, ContractTemplate contractTemplate, Offer offer,
                                  Map<String, String> fields, SignatoryInfo signatory, Applicant applicant)
            throws IOException {
        String title = contractTemplate.getDocumentKind() == ContractDocumentKind.FTC_CONTRACT
                ? "FIXED TERM EMPLOYMENT AGREEMENT"
                : "SERVICE CONTRACT";
        renderer.coverTitle(title);

        for (ContractClause clause : contractTemplate.getClauses()) {
            if (!clauseApplies(clause, offer)) continue;
            renderer.clauseHeading(clause);
            renderer.clauseBody(clause, ContractPdfRenderer.merge(clause.getBodyTemplate(), fields));
        }

        renderer.gap(20);
        renderer.signatureBlock(signatory.name().toUpperCase(Locale.ROOT), signatory.title().toUpperCase(Locale.ROOT),
                applicant.getFullName());
    }

    private boolean clauseApplies(ContractClause clause, Offer offer) {
        if (!Boolean.TRUE.equals(clause.getConditional())) {
            return true;
        }
        if (ASR_CLAUSE_CONDITION.equals(clause.getConditionKey())) {
            return Boolean.TRUE.equals(offer.getAsrClauseApplicable());
        }
        // An unrecognised condition key is treated as not satisfied, not as a reason to fail the
        // whole render — a clause nobody can evaluate should disappear quietly, not 500 a send.
        logger.warn("Unrecognised contract clause condition key '{}' — clause omitted", clause.getConditionKey());
        return false;
    }

    // ── Document kind resolution ─────────────────────────────────────────────

    private record DocumentKindPair(ContractDocumentKind letterKind, ContractDocumentKind contractKind) {}

    private DocumentKindPair resolveDocumentKindPair(OfferType offerType) {
        if (offerType == OfferType.CONTRACT_FIXED_TERM) {
            return new DocumentKindPair(ContractDocumentKind.FTC_APPOINTMENT_LETTER, ContractDocumentKind.FTC_CONTRACT);
        }
        if (offerType == OfferType.FULL_TIME_PERMANENT || offerType == OfferType.PART_TIME_PERMANENT) {
            return new DocumentKindPair(ContractDocumentKind.PERMANENT_APPOINTMENT_LETTER, ContractDocumentKind.PERMANENT_CONTRACT);
        }
        // Deliberately not mapped: no real IDC template exists for the other OfferType values
        // (CONTRACT_RENEWABLE, CONSULTANT, INTERNSHIP, APPRENTICESHIP, TEMPORARY, PROBATIONARY,
        // EXECUTIVE) — inventing a mapping from the two shapes that do exist would be guessing at
        // legal wording nobody asked this to invent.
        throw new IllegalStateException(
                "No contract document template exists for offer type " + offerType
                        + " — only CONTRACT_FIXED_TERM and FULL_TIME_PERMANENT/PART_TIME_PERMANENT are supported.");
    }

    private ContractTemplate activeTemplate(ContractDocumentKind kind) {
        return contractTemplateRepository.findActiveByDocumentKind(kind)
                .orElseGet(() -> ContractTemplate.defaultFor(kind));
    }

    /** An unsaved template shell wrapping a draft's clauses — never persisted, used only to feed
     *  the same render path {@link #activeTemplate} feeds. */
    private ContractTemplate draftTemplate(ContractDocumentKind kind, List<ContractClause> clauses) {
        ContractTemplate draft = new ContractTemplate();
        draft.setDocumentKind(kind);
        draft.setClauses(clauses);
        return draft;
    }

    // ── Merge fields ──────────────────────────────────────────────────────────

    private Applicant resolveApplicant(Offer offer) {
        if (offer.getApplication() == null || offer.getApplication().getApplicant() == null) {
            return new Applicant();
        }
        String applicantId = offer.getApplication().getApplicant().getId();
        if (applicantId == null) {
            return new Applicant();
        }
        return applicantRepository.findById(applicantId).orElseGet(Applicant::new);
    }

    private Map<String, String> buildMergeFields(Offer offer, Applicant applicant) {
        Map<String, String> fields = new LinkedHashMap<>();
        fields.put("employeeName", nullSafe(applicant.getFullName()));
        fields.put("idNumber", nullSafe(applicant.getIdPassportNumber()));
        fields.put("employeeAddress", nullSafe(applicant.getAddress()));
        fields.put("position", nullSafe(offer.getJobTitle()));
        fields.put("department", nullSafe(offer.getDepartment()));
        fields.put("division", nullSafe(offer.getDivision()));
        fields.put("remunerationPackage", formatRemuneration(offer));
        fields.put("startDate", formatDate(offer.getStartDate()));
        fields.put("effectiveDate", formatDate(offer.getStartDate()));
        fields.put("contractEndDate", formatDate(offer.getContractEndDate()));
        fields.put("asrReviewYear", offer.getAsrReviewYear() != null ? String.valueOf(offer.getAsrReviewYear()) : "");
        return fields;
    }

    private String formatRemuneration(Offer offer) {
        BigDecimal amount = offer.getBaseSalary();
        if (amount == null) return "N/A";
        String currency = offer.getCurrency() != null ? offer.getCurrency() : "ZAR";
        // No period suffix here — every clause template that merges this field already states
        // "per month"/"per annum" in its own extracted prose (the period word belongs to the
        // sentence, not the figure), so appending one here duplicated it in the rendered text.
        return String.format(Locale.ENGLISH, "%s %,.2f", currency, amount);
    }

    private String formatDate(LocalDate date) {
        return date != null ? date.format(LONG_DATE) : "N/A";
    }

    private String nullSafe(String value) {
        return value != null ? value : "";
    }

    private String lastNameOrFullName(Applicant applicant) {
        String surname = applicant.getSurname();
        if (surname == null || surname.isBlank()) {
            return applicant.getFullName();
        }
        String title = switch (nullSafe(applicant.getGender())) {
            case "Male" -> "Mr ";
            case "Female" -> "Ms ";
            // Gender is only ever "Male"/"Female" today (see GENDER_OPTIONS), but an unrecognised
            // value should fall back to the full name rather than address someone as "Dear Surname".
            default -> "";
        };
        return title.isEmpty() ? applicant.getFullName() : title + surname;
    }

    // ── Signatory (Tenant.settings) ───────────────────────────────────────────

    private record SignatoryInfo(String name, String title) {}

    private SignatoryInfo resolveSignatory() {
        try {
            Tenant tenant = tenantRepository.findById(TenantContext.requireCurrentTenant()).orElse(null);
            if (tenant == null || tenant.getSettings() == null) {
                return new SignatoryInfo(DEFAULT_SIGNATORY_NAME, DEFAULT_SIGNATORY_TITLE);
            }
            JsonNode settings = objectMapper.readTree(tenant.getSettings());
            String name = settings.has("contractSignatoryName")
                    ? settings.get("contractSignatoryName").asText(DEFAULT_SIGNATORY_NAME) : DEFAULT_SIGNATORY_NAME;
            String title = settings.has("contractSignatoryTitle")
                    ? settings.get("contractSignatoryTitle").asText(DEFAULT_SIGNATORY_TITLE) : DEFAULT_SIGNATORY_TITLE;
            return new SignatoryInfo(name, title);
        } catch (Exception e) {
            logger.warn("Could not read contract signatory from tenant settings, using default: {}", e.getMessage());
            return new SignatoryInfo(DEFAULT_SIGNATORY_NAME, DEFAULT_SIGNATORY_TITLE);
        }
    }

    // ── Annexure A (Job Profile Version) ─────────────────────────────────────

    /**
     * {@code Offer.application -> JobPosting.requisitionId -> Requisition.jobProfileId/
     * jobProfileVersionNumber -> JobProfileVersion}. Real but optional at every hop — a missing
     * link anywhere renders a placeholder page, not a 500.
     */
    private Optional<JobProfileVersion> resolveRoleProfile(Offer offer) {
        if (offer.getApplication() == null || offer.getApplication().getId() == null) {
            return Optional.empty();
        }
        Optional<Application> application = applicationRepository.findById(offer.getApplication().getId());
        if (application.isEmpty() || application.get().getJobPostingId() == null) {
            return Optional.empty();
        }
        Optional<JobPosting> jobPosting = jobPostingRepository.findById(application.get().getJobPostingId());
        if (jobPosting.isEmpty() || !jobPosting.get().isRequisitionLinked()) {
            return Optional.empty();
        }
        Optional<Requisition> requisition = requisitionRepository.findById(jobPosting.get().getRequisitionId());
        if (requisition.isEmpty() || requisition.get().getJobProfileId() == null
                || requisition.get().getJobProfileVersionNumber() == null) {
            return Optional.empty();
        }
        return jobProfileVersionRepository.findByJobProfileIdAndVersionNumber(
                requisition.get().getJobProfileId(), requisition.get().getJobProfileVersionNumber());
    }
}
