package com.arthmatic.shumelahire.service;

import com.arthmatic.shumelahire.entity.Application;
import com.arthmatic.shumelahire.entity.JobPosting;
import com.arthmatic.shumelahire.entity.Requisition;
import com.arthmatic.shumelahire.repository.ApplicantDataRepository;
import com.arthmatic.shumelahire.repository.ApplicationDataRepository;
import com.arthmatic.shumelahire.repository.JobPostingDataRepository;
import com.arthmatic.shumelahire.repository.RequisitionDataRepository;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * {@code getMyApplications} — the additive "mine" view alongside
 * {@link ApplicationManagementService#searchApplications}, which stays tenant-wide for every
 * role. One hop further than {@code JobPostingService.getMyJobPostings}.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class ApplicationManagementMyApplicationsTest {

    @Mock private ApplicationDataRepository applicationRepository;
    @Mock private ApplicantDataRepository applicantRepository;
    @Mock private NotificationService notificationService;
    @Mock private RequisitionDataRepository requisitionRepository;
    @Mock private JobPostingDataRepository jobPostingRepository;

    @InjectMocks
    private ApplicationManagementService service;

    private Requisition requisition(String id) {
        Requisition r = new Requisition();
        r.setId(id);
        r.setHiringManagerId("hm-1");
        return r;
    }

    private JobPosting posting(String id, String requisitionId) {
        JobPosting p = new JobPosting();
        p.setId(id);
        p.setRequisitionId(requisitionId);
        return p;
    }

    private Application application(String id) {
        Application a = new Application();
        a.setId(id);
        return a;
    }

    @Test
    @DisplayName("No requisitions owned skips every downstream lookup")
    void noRequisitionsSkipsDownstreamLookups() {
        when(requisitionRepository.findByHiringManagerId("hm-1")).thenReturn(List.of());

        List<Application> result = service.getMyApplications("hm-1");

        assertThat(result).isEmpty();
        verifyNoInteractions(jobPostingRepository, applicationRepository);
    }

    @Test
    @DisplayName("No job postings under the owned requisitions skips the applications lookup")
    void noJobPostingsSkipsApplicationsLookup() {
        when(requisitionRepository.findByHiringManagerId("hm-1")).thenReturn(List.of(requisition("req-1")));
        when(jobPostingRepository.findByRequisitionIdIn(List.of("req-1"))).thenReturn(List.of());

        List<Application> result = service.getMyApplications("hm-1");

        assertThat(result).isEmpty();
        verifyNoInteractions(applicationRepository);
    }

    @Test
    @DisplayName("Returns applications across every job posting under every owned requisition")
    void returnsApplicationsAcrossOwnedPostings() {
        when(requisitionRepository.findByHiringManagerId("hm-1"))
                .thenReturn(List.of(requisition("req-1"), requisition("req-2")));
        when(jobPostingRepository.findByRequisitionIdIn(List.of("req-1", "req-2")))
                .thenReturn(List.of(posting("job-1", "req-1"), posting("job-2", "req-2")));
        when(applicationRepository.findByJobPostingIdOrderBySubmittedAtDesc("job-1"))
                .thenReturn(List.of(application("app-1")));
        when(applicationRepository.findByJobPostingIdOrderBySubmittedAtDesc("job-2"))
                .thenReturn(List.of(application("app-2")));

        List<Application> result = service.getMyApplications("hm-1");

        assertThat(result).extracting(Application::getId).containsExactlyInAnyOrder("app-1", "app-2");
    }
}
