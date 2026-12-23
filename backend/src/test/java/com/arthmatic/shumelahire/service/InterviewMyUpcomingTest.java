package com.arthmatic.shumelahire.service;

import com.arthmatic.shumelahire.entity.Application;
import com.arthmatic.shumelahire.entity.Interview;
import com.arthmatic.shumelahire.entity.InterviewStatus;
import com.arthmatic.shumelahire.entity.JobPosting;
import com.arthmatic.shumelahire.entity.Requisition;
import com.arthmatic.shumelahire.repository.ApplicantDataRepository;
import com.arthmatic.shumelahire.repository.ApplicationDataRepository;
import com.arthmatic.shumelahire.repository.InterviewDataRepository;
import com.arthmatic.shumelahire.repository.InterviewFeedbackDataRepository;
import com.arthmatic.shumelahire.repository.JobPostingDataRepository;
import com.arthmatic.shumelahire.repository.RequisitionDataRepository;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * {@code getMyUpcomingInterviews} — the additive "mine" view alongside
 * {@link InterviewService#getUpcomingInterviews}, which stays tenant-wide for every role.
 * Deliberately not {@code getInterviewerSchedule}, which answers a different question
 * ("interviews I personally conduct").
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class InterviewMyUpcomingTest {

    @Mock private InterviewDataRepository interviewRepository;
    @Mock private ApplicationDataRepository applicationRepository;
    @Mock private ApplicantDataRepository applicantRepository;
    @Mock private JobPostingDataRepository jobPostingRepository;
    @Mock private InterviewFeedbackDataRepository interviewFeedbackRepository;
    @Mock private RequisitionDataRepository requisitionRepository;
    @Mock private InterviewPanelService interviewPanelService;

    private InterviewService service;

    @BeforeEach
    void setUp() {
        service = new InterviewService();
        ReflectionTestUtils.setField(service, "interviewRepository", interviewRepository);
        ReflectionTestUtils.setField(service, "applicationRepository", applicationRepository);
        ReflectionTestUtils.setField(service, "applicantRepository", applicantRepository);
        ReflectionTestUtils.setField(service, "jobPostingRepository", jobPostingRepository);
        ReflectionTestUtils.setField(service, "interviewFeedbackRepository", interviewFeedbackRepository);
        ReflectionTestUtils.setField(service, "requisitionRepository", requisitionRepository);
        ReflectionTestUtils.setField(service, "interviewPanelService", interviewPanelService);
    }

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

    private Interview interview(String id, String applicationId, InterviewStatus status, LocalDateTime scheduledAt) {
        Interview i = new Interview();
        i.setId(id);
        i.setApplicationId(applicationId);
        i.setStatus(status);
        i.setScheduledAt(scheduledAt);
        return i;
    }

    @Test
    @DisplayName("No requisitions owned skips every downstream lookup")
    void noRequisitionsSkipsDownstreamLookups() {
        when(requisitionRepository.findByHiringManagerId("hm-1")).thenReturn(List.of());

        List<Interview> result = service.getMyUpcomingInterviews("hm-1", 7);

        assertThat(result).isEmpty();
        verifyNoInteractions(jobPostingRepository, applicationRepository, interviewRepository);
    }

    @Test
    @DisplayName("Only SCHEDULED interviews within the window are returned — past, completed, and out-of-window are excluded")
    void onlyScheduledWithinWindowAreReturned() {
        when(requisitionRepository.findByHiringManagerId("hm-1")).thenReturn(List.of(requisition("req-1")));
        when(jobPostingRepository.findByRequisitionIdIn(List.of("req-1"))).thenReturn(List.of(posting("job-1", "req-1")));
        when(applicationRepository.findByJobPostingIdOrderBySubmittedAtDesc("job-1"))
                .thenReturn(List.of(application("app-1")));

        LocalDateTime now = LocalDateTime.now();
        when(interviewRepository.findByApplicationId("app-1")).thenReturn(List.of(
                interview("i-upcoming", "app-1", InterviewStatus.SCHEDULED, now.plusDays(2)),
                interview("i-completed", "app-1", InterviewStatus.COMPLETED, now.plusDays(2)),
                interview("i-past", "app-1", InterviewStatus.SCHEDULED, now.minusDays(1)),
                interview("i-too-far", "app-1", InterviewStatus.SCHEDULED, now.plusDays(30))));

        List<Interview> result = service.getMyUpcomingInterviews("hm-1", 7);

        assertThat(result).extracting(Interview::getId).containsExactly("i-upcoming");
    }
}
