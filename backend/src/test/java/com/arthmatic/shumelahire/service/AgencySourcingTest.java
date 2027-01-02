package com.arthmatic.shumelahire.service;

import com.arthmatic.shumelahire.entity.AgencyProfile;
import com.arthmatic.shumelahire.entity.AgencySourcingRequest;
import com.arthmatic.shumelahire.entity.AgencyStatus;
import com.arthmatic.shumelahire.entity.AgencySubmission;
import com.arthmatic.shumelahire.entity.Applicant;
import com.arthmatic.shumelahire.entity.Application;
import com.arthmatic.shumelahire.entity.ApplicationSource;
import com.arthmatic.shumelahire.entity.JobPosting;
import com.arthmatic.shumelahire.repository.AgencyProfileDataRepository;
import com.arthmatic.shumelahire.repository.AgencySourcingRequestDataRepository;
import com.arthmatic.shumelahire.repository.AgencySubmissionDataRepository;
import com.arthmatic.shumelahire.repository.ApplicantDataRepository;
import com.arthmatic.shumelahire.repository.ApplicationDataRepository;
import com.arthmatic.shumelahire.repository.JobPostingDataRepository;
import com.arthmatic.shumelahire.service.email.EmailTemplateRenderer;
import com.arthmatic.shumelahire.service.email.EmailTemplateRenderer.RenderedEmail;
import com.arthmatic.shumelahire.service.integration.EmailService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Register #43: accepting an agency submission previously only flipped its own status —
 * {@code linkedApplication} existed on {@code AgencySubmission} but nothing ever wrote to it, so
 * an "accepted" candidate never actually entered the pipeline. Also covers {@code requestSourcing},
 * the new "ask this agency to source for this role" step.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
@DisplayName("Agency sourcing: review-creates-application, and request-to-source")
class AgencySourcingTest {

    private static final String AGENCY_ID = "agency-1";
    private static final String JOB_ID = "job-1";
    private static final String SUBMISSION_ID = "submission-1";

    @Mock
    private AgencyProfileDataRepository agencyProfileRepository;

    @Mock
    private AgencySubmissionDataRepository agencySubmissionRepository;

    @Mock
    private JobPostingDataRepository jobPostingRepository;

    @Mock
    private ApplicantDataRepository applicantRepository;

    @Mock
    private ApplicationDataRepository applicationRepository;

    @Mock
    private AgencySourcingRequestDataRepository agencySourcingRequestRepository;

    @Mock
    private EmailService emailService;

    @Mock
    private EmailTemplateRenderer emailTemplateRenderer;

    @InjectMocks
    private AgencyPortalService service;

    private AgencyProfile agency;
    private JobPosting jobPosting;
    private AgencySubmission submission;

    @BeforeEach
    void setUp() {
        agency = new AgencyProfile();
        agency.setId(AGENCY_ID);
        agency.setAgencyName("Talent Bridge Recruitment");
        agency.setContactPerson("Nomsa Radebe");
        agency.setContactEmail("nomsa.radebe@talentbridge.co.za");
        agency.setStatus(AgencyStatus.APPROVED);

        jobPosting = new JobPosting();
        jobPosting.setId(JOB_ID);
        jobPosting.setTitle("Senior Engineer");
        jobPosting.setDepartment("Engineering");

        submission = new AgencySubmission();
        submission.setId(SUBMISSION_ID);
        submission.setAgency(agency);
        submission.setJobPosting(jobPosting);
        submission.setCandidateName("Thabo Mokoena");
        submission.setCandidateEmail("thabo.mokoena@example.com");
        submission.setCandidatePhone("+27821234567");

        when(agencySubmissionRepository.findById(SUBMISSION_ID)).thenReturn(Optional.of(submission));
        when(agencySubmissionRepository.save(any(AgencySubmission.class)))
                .thenAnswer(inv -> inv.getArgument(0));
        when(jobPostingRepository.findById(JOB_ID)).thenReturn(Optional.of(jobPosting));
        when(agencyProfileRepository.findById(AGENCY_ID)).thenReturn(Optional.of(agency));
        // This test doesn't care about the rendered content — AgencyPortalServiceEmailBrandingTest
        // owns that — just that sendEmail gets called with something.
        when(emailTemplateRenderer.render(any(com.arthmatic.shumelahire.entity.EmailTemplateKind.class), any(), any()))
                .thenReturn(new RenderedEmail("Sourcing request", "<html></html>", "plain"));
    }

    @Test
    @DisplayName("accepting a submission creates an Application and links it")
    void acceptCreatesAndLinksApplication() {
        when(applicantRepository.findByEmail("thabo.mokoena@example.com")).thenReturn(Optional.empty());
        when(applicantRepository.save(any(Applicant.class))).thenAnswer(inv -> {
            Applicant a = inv.getArgument(0);
            a.setId("applicant-1");
            return a;
        });
        when(applicationRepository.save(any(Application.class))).thenAnswer(inv -> {
            Application a = inv.getArgument(0);
            a.setId("application-1");
            return a;
        });

        AgencySubmission result = service.reviewSubmission(SUBMISSION_ID, true, "recruiter-1");

        ArgumentCaptor<Application> captor = ArgumentCaptor.forClass(Application.class);
        verify(applicationRepository).save(captor.capture());
        Application created = captor.getValue();

        assertEquals(JOB_ID, created.getJobPostingId());
        assertEquals("Senior Engineer", created.getJobTitle());
        assertEquals(ApplicationSource.AGENCY.name(), created.getApplicationSource());
        assertEquals("applicant-1", created.getApplicant().getId());
        assertEquals("application-1", result.getLinkedApplication().getId());
    }

    @Test
    @DisplayName("accepting a submission reuses an existing Applicant found by email, rather than duplicating it")
    void acceptReusesExistingApplicantByEmail() {
        Applicant existing = new Applicant("Thabo", "Mokoena", "thabo.mokoena@example.com");
        existing.setId("applicant-existing");
        when(applicantRepository.findByEmail("thabo.mokoena@example.com")).thenReturn(Optional.of(existing));
        when(applicationRepository.save(any(Application.class))).thenAnswer(inv -> inv.getArgument(0));

        service.reviewSubmission(SUBMISSION_ID, true, "recruiter-1");

        verify(applicantRepository, never()).save(any(Applicant.class));
        ArgumentCaptor<Application> captor = ArgumentCaptor.forClass(Application.class);
        verify(applicationRepository).save(captor.capture());
        assertEquals("applicant-existing", captor.getValue().getApplicant().getId());
    }

    @Test
    @DisplayName("rejecting a submission does not create anything")
    void rejectCreatesNothing() {
        AgencySubmission result = service.reviewSubmission(SUBMISSION_ID, false, "recruiter-1");

        verify(applicationRepository, never()).save(any(Application.class));
        verify(applicantRepository, never()).save(any(Applicant.class));
        assertNull(result.getLinkedApplication());
    }

    @Test
    @DisplayName("a submission with no prior sourcing request still reviews exactly as before — the field is optional")
    void reviewWithNoSourcingRequestStillWorks() {
        submission.setSourcingRequestId(null);
        when(applicantRepository.findByEmail(anyString())).thenReturn(Optional.empty());
        when(applicantRepository.save(any(Applicant.class))).thenAnswer(inv -> inv.getArgument(0));
        when(applicationRepository.save(any(Application.class))).thenAnswer(inv -> inv.getArgument(0));

        AgencySubmission result = service.reviewSubmission(SUBMISSION_ID, true, "recruiter-1");

        assertEquals(com.arthmatic.shumelahire.entity.AgencySubmissionStatus.ACCEPTED, result.getStatus());
    }

    @Test
    @DisplayName("requestSourcing writes the record and notifies the agency")
    void requestSourcingWritesAndNotifies() {
        when(agencySourcingRequestRepository.save(any(AgencySourcingRequest.class)))
                .thenAnswer(inv -> inv.getArgument(0));

        AgencySourcingRequest result = service.requestSourcing(AGENCY_ID, JOB_ID, "recruiter-1", "Need 3 senior devs");

        ArgumentCaptor<AgencySourcingRequest> captor = ArgumentCaptor.forClass(AgencySourcingRequest.class);
        verify(agencySourcingRequestRepository).save(captor.capture());
        assertEquals("recruiter-1", captor.getValue().getRequestedBy());
        assertEquals(JOB_ID, result.getJobPosting().getId());
        verify(emailService, times(1)).sendEmail(
                anyString(), anyString(), anyString());
    }

    @Test
    @DisplayName("requestSourcing refuses an agency that is not active")
    void requestSourcingRejectsInactiveAgency() {
        agency.setStatus(AgencyStatus.SUSPENDED);

        assertThrows(IllegalStateException.class,
                () -> service.requestSourcing(AGENCY_ID, JOB_ID, "recruiter-1", "msg"));
        verify(agencySourcingRequestRepository, never()).save(any(AgencySourcingRequest.class));
    }

    @Test
    @DisplayName("a failure to notify the agency must not undo the recorded sourcing request")
    void requestSourcingSurvivesEmailFailure() {
        when(agencySourcingRequestRepository.save(any(AgencySourcingRequest.class)))
                .thenAnswer(inv -> inv.getArgument(0));
        when(emailService.sendEmail(anyString(), anyString(), anyString()))
                .thenThrow(new RuntimeException("SES unavailable"));

        AgencySourcingRequest result = service.requestSourcing(AGENCY_ID, JOB_ID, "recruiter-1", "msg");

        assertEquals(JOB_ID, result.getJobPosting().getId());
        verify(agencySourcingRequestRepository, times(1)).save(any(AgencySourcingRequest.class));
    }
}
