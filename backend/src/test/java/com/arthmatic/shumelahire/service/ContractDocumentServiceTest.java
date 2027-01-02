package com.arthmatic.shumelahire.service;

import com.arthmatic.shumelahire.config.tenant.TenantContext;
import com.arthmatic.shumelahire.entity.Applicant;
import com.arthmatic.shumelahire.entity.Application;
import com.arthmatic.shumelahire.entity.ContractClause;
import com.arthmatic.shumelahire.entity.ContractDocumentKind;
import com.arthmatic.shumelahire.entity.JobPosting;
import com.arthmatic.shumelahire.entity.JobProfileVersion;
import com.arthmatic.shumelahire.entity.Offer;
import com.arthmatic.shumelahire.entity.OfferType;
import com.arthmatic.shumelahire.entity.Requisition;
import com.arthmatic.shumelahire.repository.ApplicantDataRepository;
import com.arthmatic.shumelahire.repository.ApplicationDataRepository;
import com.arthmatic.shumelahire.repository.ContractTemplateDataRepository;
import com.arthmatic.shumelahire.repository.JobPostingDataRepository;
import com.arthmatic.shumelahire.repository.JobProfileVersionDataRepository;
import com.arthmatic.shumelahire.repository.RequisitionDataRepository;
import com.arthmatic.shumelahire.repository.TenantDataRepository;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

/**
 * {@code ContractDocumentService} replaces the five-field HTML stub previously duplicated in
 * {@code KofaxSignDocService}/{@code DocuSignService} — these pin that the real merge fields
 * actually land in the rendered PDF, that the ASR clause is genuinely absent (not blank) when not
 * applicable, and that Annexure A degrades to a placeholder rather than failing when the
 * JobPosting→Requisition→JobProfile chain doesn't resolve.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class ContractDocumentServiceTest {

    @Mock
    private ContractTemplateDataRepository contractTemplateRepository;

    @Mock
    private ApplicantDataRepository applicantRepository;

    @Mock
    private ApplicationDataRepository applicationRepository;

    @Mock
    private JobPostingDataRepository jobPostingRepository;

    @Mock
    private RequisitionDataRepository requisitionRepository;

    @Mock
    private JobProfileVersionDataRepository jobProfileVersionRepository;

    @Mock
    private TenantDataRepository tenantRepository;

    @InjectMocks
    private ContractDocumentService service;

    @BeforeEach
    void setUp() {
        TenantContext.setCurrentTenant("idc");
        when(contractTemplateRepository.findActiveByDocumentKind(any())).thenReturn(Optional.empty());
        when(tenantRepository.findById(any())).thenReturn(Optional.empty());
    }

    @AfterEach
    void tearDown() {
        TenantContext.clear();
    }

    private Applicant applicant() {
        Applicant applicant = new Applicant();
        applicant.setId("applicant-1");
        applicant.setName("Thandiwe");
        applicant.setSurname("Khumalo");
        applicant.setIdPassportNumber("8501015800083");
        applicant.setAddress("12 Example Street, Sandton, 2196");
        return applicant;
    }

    private Offer offer(OfferType offerType) {
        Offer offer = new Offer();
        offer.setId("offer-1");
        offer.setOfferNumber("OFF-001");
        offer.setOfferType(offerType);
        offer.setJobTitle("Administrator");
        offer.setDepartment("ALM & Market Risk");
        offer.setDivision("Group Risk Division");
        offer.setBaseSalary(new BigDecimal("780000"));
        offer.setCurrency("ZAR");
        offer.setSalaryFrequency("ANNUALLY");
        offer.setStartDate(LocalDate.of(2027, 2, 1));
        offer.setContractEndDate(LocalDate.of(2028, 5, 14));

        Application application = new Application();
        application.setId("app-1");
        Applicant applicantStub = new Applicant();
        applicantStub.setId("applicant-1");
        application.setApplicant(applicantStub);
        offer.setApplication(application);

        when(applicantRepository.findById("applicant-1")).thenReturn(Optional.of(applicant()));
        return offer;
    }

    private String textOf(byte[] pdf) throws Exception {
        try (PDDocument document = Loader.loadPDF(pdf)) {
            return new PDFTextStripper().getText(document);
        }
    }

    @Test
    @DisplayName("an FTC offer's rendered PDF contains the real merged fields")
    void ftcOfferRendersMergedFields() throws Exception {
        when(applicationRepository.findById("app-1")).thenReturn(Optional.empty());

        String text = textOf(service.renderOfferPackage(offer(OfferType.CONTRACT_FIXED_TERM)));

        assertTrue(text.contains("Thandiwe Khumalo"), "expected the employee's name merged in, got:\n" + text);
        assertTrue(text.contains("8501015800083"), "expected the ID number merged in, got:\n" + text);
        assertTrue(text.contains("Administrator"), "expected the position merged in, got:\n" + text);
        assertTrue(text.contains("FIXED TERM EMPLOYMENT AGREEMENT"), "expected the real contract title, got:\n" + text);
        assertFalse(text.contains("{{"), "no unresolved merge token should remain, got:\n" + text);
    }

    @Test
    @DisplayName("a permanent offer with the ASR clause applicable shows the clause and the review year")
    void permanentOfferWithAsrClauseApplicable() throws Exception {
        when(applicationRepository.findById("app-1")).thenReturn(Optional.empty());
        Offer offer = offer(OfferType.FULL_TIME_PERMANENT);
        offer.setAsrClauseApplicable(true);
        offer.setAsrReviewYear(2027);

        String text = textOf(service.renderOfferPackage(offer));

        assertTrue(text.contains("annual salary review"), "expected the ASR clause to render, got:\n" + text);
        assertTrue(text.contains("2027"), "expected the review year merged in, got:\n" + text);
    }

    @Test
    @DisplayName("a permanent offer with the ASR clause not applicable omits it entirely, not just blank")
    void permanentOfferWithoutAsrClause() throws Exception {
        when(applicationRepository.findById("app-1")).thenReturn(Optional.empty());
        Offer offer = offer(OfferType.FULL_TIME_PERMANENT);
        offer.setAsrClauseApplicable(false);

        String text = textOf(service.renderOfferPackage(offer));

        assertFalse(text.contains("annual salary review"), "the ASR clause must be absent, not blank, got:\n" + text);
    }

    @Test
    @DisplayName("Annexure A renders real role-profile content when the chain resolves")
    void annexureRendersRealRoleProfile() throws Exception {
        Application application = new Application();
        application.setId("app-1");
        application.setJobPostingId("posting-1");
        when(applicationRepository.findById("app-1")).thenReturn(Optional.of(application));

        JobPosting jobPosting = new JobPosting();
        jobPosting.setId("posting-1");
        jobPosting.setRequisitionId("req-1");
        when(jobPostingRepository.findById("posting-1")).thenReturn(Optional.of(jobPosting));

        Requisition requisition = new Requisition();
        requisition.setId("req-1");
        requisition.setJobProfileId("profile-1");
        requisition.setJobProfileVersionNumber(3);
        when(requisitionRepository.findById("req-1")).thenReturn(Optional.of(requisition));

        JobProfileVersion version = new JobProfileVersion();
        version.setDescription("Leads market risk analysis across the ALM portfolio.");
        version.setResponsibilities("Model interest rate risk; report to the Risk Committee.");
        version.setRequirements("CFA or equivalent quantitative finance qualification.");
        when(jobProfileVersionRepository.findByJobProfileIdAndVersionNumber("profile-1", 3))
                .thenReturn(Optional.of(version));

        String text = textOf(service.renderOfferPackage(offer(OfferType.FULL_TIME_PERMANENT)));

        assertTrue(text.contains("Leads market risk analysis"), "expected real role-profile content, got:\n" + text);
        assertFalse(text.contains("to be attached separately"), "should not show the placeholder when the chain resolves");
    }

    @Test
    @DisplayName("Annexure A renders a placeholder, not a 500, when the chain doesn't resolve")
    void annexureFallsBackToPlaceholderWhenChainIsMissing() throws Exception {
        when(applicationRepository.findById("app-1")).thenReturn(Optional.empty());

        String text = textOf(service.renderOfferPackage(offer(OfferType.FULL_TIME_PERMANENT)));

        assertTrue(text.contains("to be attached separately"), "expected the honest placeholder, got:\n" + text);
    }

    @Test
    @DisplayName("an unsupported offer type (no real template) fails clearly rather than guessing")
    void unsupportedOfferTypeFailsClearly() {
        Offer offer = offer(OfferType.CONSULTANT);

        IllegalStateException thrown = org.junit.jupiter.api.Assertions.assertThrows(
                IllegalStateException.class, () -> service.renderOfferPackage(offer));
        assertTrue(thrown.getMessage().contains("CONSULTANT"));
    }

    @Test
    @DisplayName("previewDraft substitutes the draft's clauses for the targeted kind, without affecting the real send path")
    void previewDraftSubstitutesOnlyTheTargetedKind() throws Exception {
        when(applicationRepository.findById("app-1")).thenReturn(Optional.empty());

        ContractClause draftClause = new ContractClause();
        draftClause.setClauseNumber("1");
        draftClause.setBodyTemplate("UNIQUE_DRAFT_CLAUSE_TEXT_12345");
        draftClause.setSortOrder(0);

        String draftText = textOf(service.previewDraft(
                offer(OfferType.FULL_TIME_PERMANENT), ContractDocumentKind.PERMANENT_CONTRACT, java.util.List.of(draftClause)));
        assertTrue(draftText.contains("UNIQUE_DRAFT_CLAUSE_TEXT_12345"),
                "expected the draft clause body to render in place of the active template, got:\n" + draftText);

        String realSendText = textOf(service.renderOfferPackage(offer(OfferType.FULL_TIME_PERMANENT)));
        assertFalse(realSendText.contains("UNIQUE_DRAFT_CLAUSE_TEXT_12345"),
                "the real send path must never be affected by a draft preview");
    }
}
