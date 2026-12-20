package com.arthmatic.shumelahire.service;

import com.arthmatic.shumelahire.dto.ApplicationResponse;
import com.arthmatic.shumelahire.entity.Applicant;
import com.arthmatic.shumelahire.entity.Application;
import com.arthmatic.shumelahire.entity.PipelineStage;
import com.arthmatic.shumelahire.repository.ApplicantDataRepository;
import com.arthmatic.shumelahire.repository.ApplicationDataRepository;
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
import static org.mockito.Mockito.when;

/**
 * The frontend used to have no way to know whether {@code InterviewService.createInterview} would
 * accept a new interview for a given application — the Pipeline modal's and the record page's
 * Schedule Interview buttons rendered unconditionally, and the shared scheduler's own candidate
 * picker filtered on the wrong, coarse status enum. {@code canScheduleInterview} closes that the
 * same way {@code canCreateOffer} already does for the Offer gate: a server-computed field, set
 * from the one range {@code ApplicationLifecycleGuard} actually enforces, not a second frontend
 * copy of it.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class ApplicationServiceCanScheduleInterviewTest {

    @Mock private ApplicationDataRepository applicationRepository;
    @Mock private ApplicantDataRepository applicantRepository;
    @Mock private AuditLogService auditLogService;
    @Mock private NotificationService notificationService;
    @Mock private ApplicationLifecycleGuard applicationLifecycleGuard;

    private ApplicationService service;

    @BeforeEach
    void setUp() {
        service = new ApplicationService(applicationRepository, applicantRepository, auditLogService, notificationService);
        ReflectionTestUtils.setField(service, "applicationLifecycleGuard", applicationLifecycleGuard);
    }

    private static Application stored(String id) {
        Applicant applicant = new Applicant();
        applicant.setId("applicant-1");
        applicant.setName("Thandi");
        Application app = new Application();
        app.setId(id);
        app.setApplicant(applicant);
        return app;
    }

    @Test
    void singleRecordReadReflectsTheGuardsAnswer() {
        Application application = stored("app-1");
        when(applicationRepository.findById("app-1")).thenReturn(Optional.of(application));
        when(applicationLifecycleGuard.canTransitionWithin(
                application, PipelineStage.APPLICATION_RECEIVED, PipelineStage.FINAL_INTERVIEW))
                .thenReturn(true);

        ApplicationResponse response = service.getApplication("app-1");

        assertThat(response.isCanScheduleInterview()).isTrue();
    }

    @Test
    void singleRecordReadReflectsTheGuardsRefusal() {
        Application application = stored("app-2");
        when(applicationRepository.findById("app-2")).thenReturn(Optional.of(application));
        when(applicationLifecycleGuard.canTransitionWithin(
                application, PipelineStage.APPLICATION_RECEIVED, PipelineStage.FINAL_INTERVIEW))
                .thenReturn(false);

        ApplicationResponse response = service.getApplication("app-2");

        assertThat(response.isCanScheduleInterview()).isFalse();
    }

    @Test
    void searchResultsCarryTheSameFieldPerRow() {
        Application schedulable = stored("app-3");
        Application notSchedulable = stored("app-4");
        when(applicationRepository.findAll(PageRequest.of(0, 10)))
                .thenReturn(new PageImpl<>(List.of(schedulable, notSchedulable)));
        when(applicationLifecycleGuard.canTransitionWithin(
                schedulable, PipelineStage.APPLICATION_RECEIVED, PipelineStage.FINAL_INTERVIEW))
                .thenReturn(true);
        when(applicationLifecycleGuard.canTransitionWithin(
                notSchedulable, PipelineStage.APPLICATION_RECEIVED, PipelineStage.FINAL_INTERVIEW))
                .thenReturn(false);

        List<ApplicationResponse> results = service
                .searchApplications(null, (List<com.arthmatic.shumelahire.entity.ApplicationStatus>) null,
                        null, PageRequest.of(0, 10))
                .getContent();

        assertThat(results).extracting(ApplicationResponse::getId, ApplicationResponse::isCanScheduleInterview)
                .containsExactlyInAnyOrder(
                        org.assertj.core.groups.Tuple.tuple("app-3", true),
                        org.assertj.core.groups.Tuple.tuple("app-4", false));
    }
}
