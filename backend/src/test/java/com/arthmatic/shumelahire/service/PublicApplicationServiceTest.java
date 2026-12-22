package com.arthmatic.shumelahire.service;

import com.arthmatic.shumelahire.dto.ApplicationCreateRequest;
import com.arthmatic.shumelahire.dto.ApplicationResponse;
import com.arthmatic.shumelahire.dto.PublicApplicationRequest;
import com.arthmatic.shumelahire.entity.Applicant;
import com.arthmatic.shumelahire.entity.Document;
import com.arthmatic.shumelahire.entity.DocumentType;
import com.arthmatic.shumelahire.entity.JobAd;
import com.arthmatic.shumelahire.entity.JobAdStatus;
import com.arthmatic.shumelahire.entity.RightToWorkStatus;
import com.arthmatic.shumelahire.repository.ApplicantDataRepository;
import com.arthmatic.shumelahire.repository.ApplicationDataRepository;
import com.arthmatic.shumelahire.repository.DocumentDataRepository;
import com.arthmatic.shumelahire.repository.JobAdDataRepository;
import com.arthmatic.shumelahire.repository.JobPostingDataRepository;
import com.arthmatic.shumelahire.service.PublicApplicationService.DuplicateApplicationException;
import com.arthmatic.shumelahire.service.PublicApplicationService.JobNotOpenException;
import com.arthmatic.shumelahire.entity.EducationLevel;
import com.arthmatic.shumelahire.service.shortlisting.CandidateScoring;
import com.arthmatic.shumelahire.service.shortlisting.CvTextExtractor;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mock.web.MockMultipartFile;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PublicApplicationServiceTest {

    private static final String JOB_ID = "3b30f962-c56f-4ca6-a5be-ae9bea8cfeb0";

    @Mock private JobAdDataRepository jobAdRepository;
    @Mock private JobPostingDataRepository jobPostingRepository;
    @Mock private ApplicantDataRepository applicantRepository;
    @Mock private ApplicationDataRepository applicationRepository;
    @Mock private ApplicationService applicationService;
    @Mock private DocumentDataRepository documentRepository;
    @Mock private StorageService storageService;
    @Mock private CvTextExtractor cvTextExtractor;
    @Mock private AuditLogService auditLogService;

    @InjectMocks private PublicApplicationService service;

    private PublicApplicationRequest request;
    private MockMultipartFile cv;

    @BeforeEach
    void setUp() {
        request = validRequest();
        cv = new MockMultipartFile("cv", "thandi-cv.pdf", "application/pdf", "%PDF-1.4 cv".getBytes());

        JobAd ad = new JobAd();
        ad.setId("ad-1");
        ad.setJobPostingId(JOB_ID);
        ad.setTitle("Communications Specialist");
        ad.setDepartment("Marketing");
        ad.setStatus(JobAdStatus.PUBLISHED);
        ad.setClosingDate(LocalDate.now().plusDays(10));
        lenient().when(jobAdRepository.findByJobPostingId(JOB_ID)).thenReturn(Optional.of(ad));

        lenient().when(applicantRepository.save(any(Applicant.class))).thenAnswer(inv -> {
            Applicant a = inv.getArgument(0);
            if (a.getId() == null) a.setId("applicant-new");
            return a;
        });
        ApplicationResponse created = new ApplicationResponse();
        created.setId("application-1");
        lenient().when(applicationService.submitApplication(any())).thenReturn(created);
        lenient().when(cvTextExtractor.extract(any(), anyString(), anyString())).thenReturn("CV text");
    }

    @Test
    void newCandidateGetsAnApplicantRecordWithoutAnAccountAndTheApplicationIsFiled() throws Exception {
        when(applicantRepository.findByEmail("thandi@example.com")).thenReturn(Optional.empty());
        when(storageService.store(cv, "cvs/applicant-new")).thenReturn("cvs/applicant-new/key.pdf");

        PublicApplicationService.Result result = service.apply(request, cv);

        assertThat(result.applicationId()).isEqualTo("application-1");
        assertThat(result.jobTitle()).isEqualTo("Communications Specialist");
        assertThat(result.hasAccount()).isFalse();

        ArgumentCaptor<Applicant> applicant = ArgumentCaptor.forClass(Applicant.class);
        verify(applicantRepository).save(applicant.capture());
        Applicant saved = applicant.getValue();
        assertThat(saved.getEmail()).isEqualTo("thandi@example.com");
        assertThat(saved.getUserId()).isNull();
        assertThat(saved.getSource()).isEqualTo("PUBLIC_APPLICATION");
        assertThat(saved.getIdPassportNumber()).isEqualTo("9001015009087");
        assertThat(saved.getCitizenshipStatus()).isEqualTo("South African or permanent resident");
        assertThat(saved.getRightToWorkStatus()).isEqualTo(RightToWorkStatus.SOUTH_AFRICAN_CITIZEN);
        assertThat(saved.getRace()).isEqualTo("African");
        assertThat(saved.getNationality()).isEqualTo("South Africa");
        assertThat(saved.getHighestQualification()).isEqualTo("Bachelors Degree");
        assertThat(saved.getYearsInCurrentRole()).isEqualTo("2 - 4 years");
        assertThat(saved.getDisabilityDetails()).isNull();

        // Register #63/#74's companion gap: Skills/Experience/Education used to be stored in shapes
        // the shortlisting scoring engine cannot read at all, so every public applicant's score was
        // built from at most two of five dimensions. These assert the actual pipe end to end —
        // the stored JSON, read back through CandidateScoring's own parsers — not just that some
        // string got set.
        assertThat(CandidateScoring.parseHighestEducation(saved.getEducation()))
                .as("the free-text qualification name wins over the coarse dropdown")
                .isEqualTo(EducationLevel.BACHELORS);
        assertThat(CandidateScoring.parseExperienceYears(saved.getExperience()))
                .as("the lower bound of the '2 - 4 years' bucket")
                .isEqualTo(2);
        assertThat(CandidateScoring.parseSkills(saved.getSkills()))
                .containsExactly("Stakeholder Engagement", "Media Relations");

        ArgumentCaptor<ApplicationCreateRequest> create = ArgumentCaptor.forClass(ApplicationCreateRequest.class);
        verify(applicationService).submitApplication(create.capture());
        assertThat(create.getValue().getJobAdId()).isEqualTo(JOB_ID);
        assertThat(create.getValue().getApplicantId()).isEqualTo("applicant-new");
        assertThat(create.getValue().getReferralSource()).isEqualTo("LinkedIn");
        assertThat(create.getValue().getPrivacyConsentAt()).isNotNull();

        ArgumentCaptor<Document> document = ArgumentCaptor.forClass(Document.class);
        verify(documentRepository).save(document.capture());
        assertThat(document.getValue().getType()).isEqualTo(DocumentType.CV);
        assertThat(document.getValue().getApplicationId()).isEqualTo("application-1");
        assertThat(document.getValue().getUrl()).isEqualTo("cvs/applicant-new/key.pdf");
        assertThat(document.getValue().getExtractedText()).isEqualTo("CV text");
    }

    @Test
    void existingCandidateProfileIsNeverOverwrittenOnlyFilledIn() throws Exception {
        Applicant existing = new Applicant();
        existing.setId("applicant-7");
        existing.setUserId("user-7");
        existing.setEmail("thandi@example.com");
        existing.setName("Thandi");
        existing.setSurname("Molefe");
        existing.setPhone("+27 82 111 1111");
        existing.setIdPassportNumber("ORIGINAL-ID");
        when(applicantRepository.findByEmail("thandi@example.com")).thenReturn(Optional.of(existing));
        when(applicationRepository.existsByApplicantIdAndJobPostingId("applicant-7", JOB_ID)).thenReturn(false);
        when(storageService.store(any(), anyString())).thenReturn("key");

        request.setFirstName("Someone");
        request.setIdPassportNumber("ATTACKER-ID");

        PublicApplicationService.Result result = service.apply(request, cv);

        assertThat(result.hasAccount()).isTrue();
        assertThat(existing.getName()).isEqualTo("Thandi");
        assertThat(existing.getIdPassportNumber()).isEqualTo("ORIGINAL-ID");
        assertThat(existing.getPhone()).isEqualTo("+27 82 111 1111");
        // Blanks are filled.
        assertThat(existing.getNationality()).isEqualTo("South Africa");
        assertThat(CandidateScoring.parseHighestEducation(existing.getEducation())).isEqualTo(EducationLevel.BACHELORS);
        assertThat(CandidateScoring.parseExperienceYears(existing.getExperience())).isEqualTo(2);
        assertThat(CandidateScoring.parseSkills(existing.getSkills()))
                .containsExactly("Stakeholder Engagement", "Media Relations");
    }

    @Test
    void secondApplicationForTheSameJobIsRefusedBeforeAnythingIsStored() throws Exception {
        Applicant existing = new Applicant();
        existing.setId("applicant-7");
        when(applicantRepository.findByEmail("thandi@example.com")).thenReturn(Optional.of(existing));
        when(applicationRepository.existsByApplicantIdAndJobPostingId("applicant-7", JOB_ID)).thenReturn(true);

        assertThrows(DuplicateApplicationException.class, () -> service.apply(request, cv));
        verify(storageService, never()).store(any(), anyString());
        verify(applicationService, never()).submitApplication(any());
    }

    @Test
    void closedAdvertRefusesApplications() {
        JobAd closed = new JobAd();
        closed.setStatus(JobAdStatus.PUBLISHED);
        closed.setClosingDate(LocalDate.now().minusDays(1));
        when(jobAdRepository.findByJobPostingId(JOB_ID)).thenReturn(Optional.of(closed));

        assertThrows(JobNotOpenException.class, () -> service.apply(request, cv));
    }

    @Test
    void unpublishedAdvertRefusesApplications() {
        JobAd draft = new JobAd();
        draft.setStatus(JobAdStatus.UNPUBLISHED);
        when(jobAdRepository.findByJobPostingId(JOB_ID)).thenReturn(Optional.of(draft));

        assertThrows(JobNotOpenException.class, () -> service.apply(request, cv));
    }

    @Test
    void unknownJobRefusesApplications() {
        when(jobAdRepository.findByJobPostingId("nope")).thenReturn(Optional.empty());
        when(jobAdRepository.findById("nope")).thenReturn(Optional.empty());
        when(jobPostingRepository.findById("nope")).thenReturn(Optional.empty());
        request.setJobId("nope");

        assertThrows(JobNotOpenException.class, () -> service.apply(request, cv));
    }

    @Test
    void cvIsRequiredAndMustBeADocument() {
        assertThrows(IllegalArgumentException.class, () -> service.apply(request, null));
        MockMultipartFile exe = new MockMultipartFile("cv", "cv.exe", "application/x-msdownload", new byte[]{1});
        assertThrows(IllegalArgumentException.class, () -> service.apply(request, exe));
        MockMultipartFile huge = new MockMultipartFile("cv", "cv.pdf", "application/pdf",
                new byte[(int) PublicApplicationService.MAX_CV_BYTES + 1]);
        assertThrows(IllegalArgumentException.class, () -> service.apply(request, huge));
    }

    @Test
    void qualificationDocumentsAreStoredAsQualificationsOnTheApplication() throws Exception {
        when(applicantRepository.findByEmail("thandi@example.com")).thenReturn(Optional.empty());
        when(storageService.store(any(), anyString())).thenReturn("key");
        MockMultipartFile degree = new MockMultipartFile("qualifications", "bcom.pdf", "application/pdf", "%PDF".getBytes());
        MockMultipartFile scan = new MockMultipartFile("qualifications", "matric.jpg", "image/jpeg", new byte[]{1, 2});

        service.apply(request, cv, List.of(degree, scan));

        verify(storageService).store(degree, "qualifications/applicant-new");
        verify(storageService).store(scan, "qualifications/applicant-new");
        ArgumentCaptor<Document> documents = ArgumentCaptor.forClass(Document.class);
        verify(documentRepository, times(3)).save(documents.capture());
        assertThat(documents.getAllValues()).extracting(Document::getType)
                .containsExactly(DocumentType.CV, DocumentType.QUALIFICATION, DocumentType.QUALIFICATION);
        assertThat(documents.getAllValues()).extracting(Document::getApplicationId).containsOnly("application-1");
        assertThat(documents.getAllValues().get(2).getFilename()).isEqualTo("matric.jpg");
    }

    @Test
    void qualificationRulesAreCheckedBeforeAnythingIsStored() throws Exception {
        MockMultipartFile exe = new MockMultipartFile("qualifications", "degree.exe", "application/x-msdownload", new byte[]{1});
        assertThrows(IllegalArgumentException.class, () -> service.apply(request, cv, List.of(exe)));

        MockMultipartFile one = new MockMultipartFile("qualifications", "q.pdf", "application/pdf", new byte[]{1});
        assertThrows(IllegalArgumentException.class,
                () -> service.apply(request, cv, List.of(one, one, one, one, one, one)));

        MockMultipartFile big = new MockMultipartFile("qualifications", "q.pdf", "application/pdf",
                new byte[(int) (PublicApplicationService.MAX_TOTAL_UPLOAD_BYTES - cv.getSize() + 1)]);
        assertThrows(IllegalArgumentException.class, () -> service.apply(request, cv, List.of(big)));

        verify(storageService, never()).store(any(), anyString());
        verify(applicationService, never()).submitApplication(any());
    }

    @Test
    void rightToWorkProofIsRequiredForEveryStatusOtherThanSouthAfricanCitizen() throws Exception {
        request.setRightToWorkStatus("PERMANENT_RESIDENT");

        assertThrows(IllegalArgumentException.class, () -> service.apply(request, cv));
        verify(storageService, never()).store(any(), anyString());
        verify(applicationService, never()).submitApplication(any());
    }

    @Test
    void rightToWorkProofMustBeARecognisedDocument() throws Exception {
        request.setRightToWorkStatus("WORK_PERMIT_VISA_HOLDER");
        MockMultipartFile exe = new MockMultipartFile("rightToWorkProof", "visa.exe", "application/x-msdownload", new byte[]{1});

        assertThrows(IllegalArgumentException.class, () -> service.apply(request, cv, List.of(), exe));
        verify(storageService, never()).store(any(), anyString());
    }

    @Test
    void rightToWorkProofSucceedsWhenAttachedForANonCitizenStatus() throws Exception {
        when(applicantRepository.findByEmail("thandi@example.com")).thenReturn(Optional.empty());
        when(storageService.store(any(), anyString())).thenReturn("key");
        request.setRightToWorkStatus("NATURALIZED_SA_CITIZEN");
        // The old yes/no pair can't tell a naturalised citizen apart from a foreign national —
        // exactly the gap this register item exists to close — so it is left answering "No" here.
        request.setSaCitizenOrPermanentResident("No");
        request.setWorkPermit("No");
        MockMultipartFile certificate = new MockMultipartFile(
                "rightToWorkProof", "naturalisation-certificate.pdf", "application/pdf", "%PDF".getBytes());

        service.apply(request, cv, List.of(), certificate);

        verify(storageService).store(certificate, "right-to-work/applicant-new");
        ArgumentCaptor<Document> documents = ArgumentCaptor.forClass(Document.class);
        verify(documentRepository, times(2)).save(documents.capture());
        assertThat(documents.getAllValues()).extracting(Document::getType)
                .containsExactly(DocumentType.CV, DocumentType.RIGHT_TO_WORK_PROOF);
        assertThat(documents.getAllValues().get(1).getApplicationId()).isEqualTo("application-1");

        ArgumentCaptor<Applicant> applicant = ArgumentCaptor.forClass(Applicant.class);
        verify(applicantRepository).save(applicant.capture());
        assertThat(applicant.getValue().getRightToWorkStatus()).isEqualTo(RightToWorkStatus.NATURALIZED_SA_CITIZEN);
        // The voluntary, reporting-only EE field must stay completely unaffected by this gate.
        assertThat(applicant.getValue().getCitizenshipStatus()).isEqualTo("Foreign national");
    }

    @Test
    void southAfricanCitizenNeedsNoRightToWorkProof() throws Exception {
        when(applicantRepository.findByEmail("thandi@example.com")).thenReturn(Optional.empty());
        when(storageService.store(cv, "cvs/applicant-new")).thenReturn("key");

        service.apply(request, cv);

        ArgumentCaptor<Document> documents = ArgumentCaptor.forClass(Document.class);
        verify(documentRepository, times(1)).save(documents.capture());
        assertThat(documents.getAllValues()).extracting(Document::getType).containsExactly(DocumentType.CV);
    }

    @Test
    void signedInApplicantsAnswersUpdateTheirOwnProfile() throws Exception {
        Applicant me = new Applicant();
        me.setId("applicant-7");
        me.setUserId("user-7");
        me.setEmail("thandi@example.com");
        me.setName("Old");
        me.setIdPassportNumber("OLD-ID");
        me.setPhone("+27 11 111 1111");
        when(applicantRepository.findById("applicant-7")).thenReturn(Optional.of(me));
        when(applicationRepository.existsByApplicantIdAndJobPostingId("applicant-7", JOB_ID)).thenReturn(false);
        when(storageService.store(any(), anyString())).thenReturn("key");

        PublicApplicationService.Result result = service.applyAsApplicant("applicant-7", request, cv, List.of());

        assertThat(result.hasAccount()).isTrue();
        assertThat(result.referenceNumber()).startsWith("APP-");
        assertThat(me.getName()).isEqualTo("Thandi");
        assertThat(me.getIdPassportNumber()).isEqualTo("9001015009087");
        assertThat(me.getPhone()).isEqualTo("+27 82 000 0000");
        assertThat(me.getNationality()).isEqualTo("South Africa");
        assertThat(me.getEmail()).isEqualTo("thandi@example.com");
        assertThat(CandidateScoring.parseHighestEducation(me.getEducation())).isEqualTo(EducationLevel.BACHELORS);
        assertThat(CandidateScoring.parseExperienceYears(me.getExperience())).isEqualTo(2);
        assertThat(CandidateScoring.parseSkills(me.getSkills()))
                .containsExactly("Stakeholder Engagement", "Media Relations");
        ArgumentCaptor<ApplicationCreateRequest> create = ArgumentCaptor.forClass(ApplicationCreateRequest.class);
        verify(applicationService).submitApplication(create.capture());
        assertThat(create.getValue().getApplicantId()).isEqualTo("applicant-7");
        assertThat(create.getValue().getJobTitle()).isEqualTo("Communications Specialist");
    }

    @Test
    void signedInApplicantCannotApplyTwiceForTheSameJob() {
        Applicant me = new Applicant();
        me.setId("applicant-7");
        when(applicantRepository.findById("applicant-7")).thenReturn(Optional.of(me));
        when(applicationRepository.existsByApplicantIdAndJobPostingId("applicant-7", JOB_ID)).thenReturn(true);

        assertThrows(DuplicateApplicationException.class,
                () -> service.applyAsApplicant("applicant-7", request, cv, List.of()));
    }

    @Test
    void foreignNationalWithPermitIsRecordedAsWorkPermit() {
        request.setSaCitizenOrPermanentResident("No");
        request.setWorkPermit("Yes");
        assertThat(PublicApplicationService.citizenshipStatus(request)).isEqualTo("Work permit");
        request.setWorkPermit("No");
        assertThat(PublicApplicationService.citizenshipStatus(request)).isEqualTo("Foreign national");
    }

    @Test
    void formRulesMatchTheTalentLinkForm() {
        Validator validator = Validation.buildDefaultValidatorFactory().getValidator();
        assertThat(validator.validate(request)).isEmpty();

        PublicApplicationRequest noConsent = validRequest();
        noConsent.setPrivacyConsent(false);
        assertThat(validator.validate(noConsent)).extracting(v -> v.getMessage())
                .contains("You must agree to the Data Privacy Statement to apply");

        PublicApplicationRequest noPermitAnswer = validRequest();
        noPermitAnswer.setSaCitizenOrPermanentResident("No");
        assertThat(validator.validate(noPermitAnswer)).extracting(v -> v.getMessage())
                .contains("Tell us whether you have a work permit or are eligible to work in South Africa");

        PublicApplicationRequest noDisabilityDetail = validRequest();
        noDisabilityDetail.setDisability("Yes");
        assertThat(validator.validate(noDisabilityDetail)).extracting(v -> v.getMessage())
                .contains("Please specify the nature of your disability");

        PublicApplicationRequest noRightToWorkStatus = validRequest();
        noRightToWorkStatus.setRightToWorkStatus("");
        assertThat(validator.validate(noRightToWorkStatus)).extracting(v -> v.getMessage())
                .contains("Tell us your citizenship / right-to-work status");

        PublicApplicationRequest unrecognisedRightToWorkStatus = validRequest();
        unrecognisedRightToWorkStatus.setRightToWorkStatus("SOMETHING_ELSE");
        assertThat(validator.validate(unrecognisedRightToWorkStatus)).extracting(v -> v.getMessage())
                .contains("Citizenship / right-to-work status is not a recognised value");
    }

    private static PublicApplicationRequest validRequest() {
        PublicApplicationRequest r = new PublicApplicationRequest();
        r.setJobId(JOB_ID);
        r.setFirstName("Thandi");
        r.setLastName("Molefe");
        r.setEmail("Thandi@Example.com");
        r.setMobilePhone("+27 82 000 0000");
        r.setSaCitizenOrPermanentResident("Yes");
        r.setRightToWorkStatus("SOUTH_AFRICAN_CITIZEN");
        r.setIdPassportNumber("9001015009087");
        r.setEthnicity("African");
        r.setGender("Female");
        r.setDisability("No");
        r.setNationality("South Africa");
        r.setHighestQualification("Bachelors Degree");
        r.setQualificationName("BCom Accounting");
        r.setCurrentJobTitle("Communications Officer");
        r.setYearsInCurrentRole("2 - 4 years");
        r.setSkills(List.of("Stakeholder Engagement", "Media Relations"));
        r.setReferralSource("LinkedIn");
        r.setPrivacyConsent(true);
        return r;
    }
}
