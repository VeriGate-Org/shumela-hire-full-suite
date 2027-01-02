package com.arthmatic.shumelahire.service;

import com.arthmatic.shumelahire.entity.AgencyProfile;
import com.arthmatic.shumelahire.entity.AgencyStatus;
import com.arthmatic.shumelahire.entity.JobPosting;
import com.arthmatic.shumelahire.repository.AgencyProfileDataRepository;
import com.arthmatic.shumelahire.repository.AgencySourcingRequestDataRepository;
import com.arthmatic.shumelahire.repository.EmailTemplateDataRepository;
import com.arthmatic.shumelahire.repository.JobPostingDataRepository;
import com.arthmatic.shumelahire.service.email.EmailTemplateRenderer;
import com.arthmatic.shumelahire.service.integration.EmailService;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Register #127 PR C: {@code notifyAgencyOfSourcingRequest} is the one email-bound composer in
 * this class — an external agency, not a ShumelaHire account holder, same externality as
 * {@code ReferenceCheckService}'s referee emails. Goes through {@code EmailBrandKit} the same
 * generic way most of {@code NotificationService}'s composers do.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class AgencyPortalServiceEmailBrandingTest {

    @Mock private AgencyProfileDataRepository agencyProfileRepository;
    @Mock private JobPostingDataRepository jobPostingRepository;
    @Mock private AgencySourcingRequestDataRepository agencySourcingRequestRepository;
    @Mock private EmailService emailService;
    @Mock private EmailTemplateDataRepository emailTemplateDataRepository;

    private AgencyPortalService service;

    @BeforeEach
    void setUp() {
        service = new AgencyPortalService();
        ReflectionTestUtils.setField(service, "agencyProfileRepository", agencyProfileRepository);
        ReflectionTestUtils.setField(service, "jobPostingRepository", jobPostingRepository);
        ReflectionTestUtils.setField(service, "agencySourcingRequestRepository", agencySourcingRequestRepository);
        ReflectionTestUtils.setField(service, "emailService", emailService);
        // A real renderer over the real classpath default (register #141's PR A3) — this test
        // asserts exact rendered content, so a mocked renderer would make that vacuous.
        when(emailTemplateDataRepository.findActiveByKind(org.mockito.ArgumentMatchers.any()))
                .thenReturn(Optional.empty());
        ReflectionTestUtils.setField(service, "emailTemplateRenderer",
                new EmailTemplateRenderer(emailTemplateDataRepository, "https://dev.shumelahire.co.za"));
        when(agencySourcingRequestRepository.save(org.mockito.ArgumentMatchers.any()))
                .thenAnswer(inv -> inv.getArgument(0));
    }

    private AgencyProfile activeAgency() {
        AgencyProfile agency = new AgencyProfile();
        agency.setId("agency-1");
        agency.setAgencyName("Talent Partners");
        agency.setContactPerson("Lebo Dube");
        agency.setContactEmail("lebo@talentpartners.co.za");
        agency.setStatus(AgencyStatus.APPROVED);
        return agency;
    }

    private JobPosting jobPosting() {
        JobPosting jobPosting = new JobPosting();
        jobPosting.setId("job-1");
        jobPosting.setTitle("Investment Analyst");
        jobPosting.setDepartment("Corporate Finance");
        return jobPosting;
    }

    @Test
    @DisplayName("the sourcing-request email to the agency is real branded HTML, not raw plain text")
    void sourcingRequestEmailIsBranded() {
        when(agencyProfileRepository.findById("agency-1")).thenReturn(Optional.of(activeAgency()));
        when(jobPostingRepository.findById("job-1")).thenReturn(Optional.of(jobPosting()));

        service.requestSourcing("agency-1", "job-1", "recruiter-1", "Looking for a CFA-qualified candidate.");

        ArgumentCaptor<String> htmlCaptor = ArgumentCaptor.forClass(String.class);
        verify(emailService).sendEmail(eq("lebo@talentpartners.co.za"), anyString(), htmlCaptor.capture());
        String html = htmlCaptor.getValue();
        assertTrue(html.contains("<!doctype html>"));
        assertTrue(html.contains("Investment Analyst"));
        assertTrue(html.contains("Looking for a CFA-qualified candidate."));
        assertTrue(html.contains("The ShumelaHire Team"));
        assertTrue(!html.contains("HR Team"));
    }

    @Test
    @DisplayName("a failure to email the agency does not undo the recorded sourcing request")
    void emailFailureDoesNotUndoTheRequest() {
        when(agencyProfileRepository.findById("agency-1")).thenReturn(Optional.of(activeAgency()));
        when(jobPostingRepository.findById("job-1")).thenReturn(Optional.of(jobPosting()));
        when(emailService.sendEmail(anyString(), anyString(), anyString()))
                .thenThrow(new RuntimeException("SES is down"));

        service.requestSourcing("agency-1", "job-1", "recruiter-1", "No further details provided.");

        verify(agencySourcingRequestRepository).save(org.mockito.ArgumentMatchers.any());
    }
}
