package com.arthmatic.shumelahire.service;

import com.arthmatic.shumelahire.dto.ApplicationResponse;
import com.arthmatic.shumelahire.entity.Applicant;
import com.arthmatic.shumelahire.entity.Application;
import com.arthmatic.shumelahire.entity.ApplicationStatus;
import com.arthmatic.shumelahire.entity.JobPosting;
import com.arthmatic.shumelahire.repository.ApplicantDataRepository;
import com.arthmatic.shumelahire.repository.ApplicationDataRepository;
import com.arthmatic.shumelahire.repository.JobPostingDataRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * The Candidate step's requisition-first picker (reg #92's successor) needs to group search
 * results by requisition, not just job posting — Application only ever carried jobPostingId, and
 * one requisition can have several postings. requisitionId is resolved here rather than added to
 * the Application entity itself, since it's derived (JobPosting.requisitionId), not stored data.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class ApplicationServiceRequisitionIdTest {

    @Mock private ApplicationDataRepository applicationRepository;
    @Mock private ApplicantDataRepository applicantRepository;
    @Mock private AuditLogService auditLogService;
    @Mock private NotificationService notificationService;
    @Mock private ApplicationLifecycleGuard applicationLifecycleGuard;
    @Mock private JobPostingDataRepository jobPostingRepository;

    private ApplicationService service;

    @BeforeEach
    void setUp() {
        service = new ApplicationService(applicationRepository, applicantRepository, auditLogService, notificationService);
        ReflectionTestUtils.setField(service, "applicationLifecycleGuard", applicationLifecycleGuard);
    }

    private static Application stored(String id, String jobPostingId) {
        Applicant applicant = new Applicant();
        applicant.setId("applicant-1");
        applicant.setName("Thandi");
        Application app = new Application();
        app.setId(id);
        app.setApplicant(applicant);
        app.setJobPostingId(jobPostingId);
        return app;
    }

    private static JobPosting linkedPosting(String id, String requisitionId) {
        JobPosting posting = new JobPosting();
        posting.setId(id);
        posting.setRequisitionId(requisitionId);
        return posting;
    }

    private List<ApplicationResponse> search(List<Application> applications) {
        when(applicationRepository.findAll(PageRequest.of(0, 10)))
                .thenReturn(new PageImpl<>(applications));
        // Not what this test is about — every application is schedulable so the field being
        // asserted on (requisitionId) is the only thing that varies between rows.
        when(applicationLifecycleGuard.canTransitionWithin(any(), any(), any())).thenReturn(true);
        return service
                .searchApplications(null, (List<ApplicationStatus>) null, null, PageRequest.of(0, 10))
                .getContent();
    }

    @Test
    void requisitionIdIsNullWithoutTheOptionalRepository() {
        // jobPostingRepository never wired — the field stays null, matching its own
        // @Autowired(required = false) default in production when no bean satisfies it.
        List<ApplicationResponse> results = search(List.of(stored("app-1", "posting-1")));

        assertThat(results).singleElement().extracting(ApplicationResponse::getRequisitionId).isNull();
    }

    @Test
    void resolvesRequisitionIdFromTheLinkedJobPosting() {
        ReflectionTestUtils.setField(service, "jobPostingRepository", jobPostingRepository);
        when(jobPostingRepository.findById("posting-1"))
                .thenReturn(Optional.of(linkedPosting("posting-1", "req-42")));

        List<ApplicationResponse> results = search(List.of(stored("app-1", "posting-1")));

        assertThat(results).singleElement().extracting(ApplicationResponse::getRequisitionId).isEqualTo("req-42");
    }

    @Test
    void requisitionIdIsNullWhenThePostingHasNoRequisitionLinked() {
        ReflectionTestUtils.setField(service, "jobPostingRepository", jobPostingRepository);
        when(jobPostingRepository.findById("posting-1"))
                .thenReturn(Optional.of(linkedPosting("posting-1", null)));

        List<ApplicationResponse> results = search(List.of(stored("app-1", "posting-1")));

        assertThat(results).singleElement().extracting(ApplicationResponse::getRequisitionId).isNull();
    }

    @Test
    void distinctApplicationsSharingAJobPostingLookItUpOnlyOnce() {
        ReflectionTestUtils.setField(service, "jobPostingRepository", jobPostingRepository);
        when(jobPostingRepository.findById("posting-1"))
                .thenReturn(Optional.of(linkedPosting("posting-1", "req-42")));

        List<ApplicationResponse> results = search(
                List.of(stored("app-1", "posting-1"), stored("app-2", "posting-1")));

        assertThat(results).extracting(ApplicationResponse::getRequisitionId)
                .containsExactlyInAnyOrder("req-42", "req-42");
        verify(jobPostingRepository, times(1)).findById("posting-1");
    }
}
