package com.arthmatic.shumelahire.service;

import com.arthmatic.shumelahire.dto.ApplicationCreateRequest;
import com.arthmatic.shumelahire.dto.ApplicationResponse;
import com.arthmatic.shumelahire.entity.Applicant;
import com.arthmatic.shumelahire.entity.Application;
import com.arthmatic.shumelahire.repository.ApplicantDataRepository;
import com.arthmatic.shumelahire.repository.ApplicationDataRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * "My Applications" listed cards naming no job: the signed-in form posted only the job id, so the
 * stored title was empty. Applications now carry the job, both when filed and when read back.
 */
@ExtendWith(MockitoExtension.class)
class ApplicationServiceJobDetailsTest {

    @Mock private ApplicationDataRepository applicationRepository;
    @Mock private ApplicantDataRepository applicantRepository;
    @Mock private AuditLogService auditLogService;
    @Mock private NotificationService notificationService;
    @Mock private ApplicationJobDetailsResolver resolver;
    @Mock private ApplicationLifecycleGuard applicationLifecycleGuard;

    private ApplicationService service;

    private static final ApplicationJobDetailsResolver.JobDetails JOB = new ApplicationJobDetailsResolver.JobDetails(
            "Communications Specialist", "Marketing", "Sandton", "FULL_TIME", "Lead our communications.",
            "Degree in communications", "Medical aid", LocalDate.of(2027, 1, 31));

    @BeforeEach
    void setUp() {
        service = new ApplicationService(applicationRepository, applicantRepository, auditLogService, notificationService);
        service.setJobDetailsResolver(resolver);
        ReflectionTestUtils.setField(service, "applicationLifecycleGuard", applicationLifecycleGuard);
    }

    private static Application stored(String id, String jobId, String title) {
        Applicant applicant = new Applicant();
        applicant.setId("applicant-1");
        applicant.setName("Arthur");
        Application app = new Application();
        app.setId(id);
        app.setApplicant(applicant);
        app.setJobPostingId(jobId);
        app.setJobTitle(title);
        app.setSubmittedAt(LocalDateTime.of(2026, 12, 19, 9, 0));
        return app;
    }

    @Test
    void myApplicationsNameTheJobEvenWhenTheRecordDoesNot() {
        when(applicationRepository.findByApplicantIdOrderBySubmittedAtDesc("applicant-1")).thenReturn(List.of(
                stored("a1", "job-1", null), stored("a2", "job-1", "")));
        when(resolver.resolve("job-1")).thenReturn(JOB);

        List<ApplicationResponse> mine = service.getApplicationsByApplicant("applicant-1");

        assertThat(mine).extracting(ApplicationResponse::getJobTitle).containsOnly("Communications Specialist");
        ApplicationResponse first = mine.get(0);
        assertThat(first.getDepartment()).isEqualTo("Marketing");
        assertThat(first.getLocation()).isEqualTo("Sandton");
        assertThat(first.getEmploymentType()).isEqualTo("FULL_TIME");
        assertThat(first.getJobDescription()).isEqualTo("Lead our communications.");
        assertThat(first.getReferenceNumber()).matches("APP-2026-[0-9A-Z]{8}");
        // One lookup per job, however many applications share it.
        verify(resolver, times(1)).resolve("job-1");
    }

    @Test
    void aStoredTitleIsKept() {
        when(applicationRepository.findByApplicantIdOrderBySubmittedAtDesc("applicant-1"))
                .thenReturn(List.of(stored("a1", "job-1", "Comms Specialist (Contract)")));
        when(resolver.resolve("job-1")).thenReturn(JOB);

        assertThat(service.getApplicationsByApplicant("applicant-1").get(0).getJobTitle())
                .isEqualTo("Comms Specialist (Contract)");
    }

    @Test
    void submittingWithOnlyAJobIdStoresTheJobTitleAndDepartment() {
        Applicant applicant = new Applicant();
        applicant.setId("applicant-1");
        when(applicantRepository.findById("applicant-1")).thenReturn(Optional.of(applicant));
        when(resolver.resolve("job-1")).thenReturn(JOB);
        when(applicationRepository.save(any(Application.class))).thenAnswer(inv -> {
            Application a = inv.getArgument(0);
            a.setId("new");
            return a;
        });

        ApplicationCreateRequest request = new ApplicationCreateRequest();
        request.setApplicantId("applicant-1");
        request.setJobAdId("job-1");
        service.submitApplication(request);

        ArgumentCaptor<Application> saved = ArgumentCaptor.forClass(Application.class);
        verify(applicationRepository).save(saved.capture());
        assertThat(saved.getValue().getJobTitle()).isEqualTo("Communications Specialist");
        assertThat(saved.getValue().getDepartment()).isEqualTo("Marketing");
    }
}
