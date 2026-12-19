package com.arthmatic.shumelahire.service;

import com.arthmatic.shumelahire.entity.Applicant;
import com.arthmatic.shumelahire.entity.Application;
import com.arthmatic.shumelahire.entity.ApplicationStatus;
import com.arthmatic.shumelahire.entity.PipelineStage;
import com.arthmatic.shumelahire.repository.ApplicantDataRepository;
import com.arthmatic.shumelahire.repository.ApplicationDataRepository;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * The actual fix for the dual-write-path gap: {@code PUT /api/applications/{id}/status} used to
 * apply a status change — and drag {@code pipelineStage} along with it via
 * {@code alignPipelineStage} — without ever consulting {@link ApplicationLifecycleGuard}, unlike
 * the pipeline board's own move endpoint. These pin that it now does, identically.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class ApplicationServiceStatusTransitionTest {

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

    private Application stored(ApplicationStatus status, PipelineStage stage) {
        Applicant applicant = new Applicant();
        applicant.setId("applicant-1");
        Application app = new Application();
        app.setId("app-1");
        app.setApplicant(applicant);
        app.setStatus(status);
        app.setPipelineStage(stage);
        return app;
    }

    @Test
    @DisplayName("Moving from Reference Check to Offer Pending now consults the lifecycle guard with the real from/to stages")
    void callsGuardWithRealFromAndToStages() {
        Application app = stored(ApplicationStatus.REFERENCE_CHECK, PipelineStage.BACKGROUND_CHECK);
        when(applicationRepository.findById("app-1")).thenReturn(Optional.of(app));
        when(applicationRepository.save(any(Application.class))).thenAnswer(inv -> inv.getArgument(0));

        service.updateApplicationStatus("app-1", ApplicationStatus.OFFER_PENDING, "notes", "hr-1");

        verify(applicationLifecycleGuard).requireTransitionPreconditions(
                eq(app), eq(PipelineStage.BACKGROUND_CHECK), eq(PipelineStage.OFFER_PREPARATION));
    }

    @Test
    @DisplayName("A guard refusal (e.g. background checks not clear) blocks the status update outright — nothing is saved")
    void guardRefusalBlocksTheUpdate() {
        Application app = stored(ApplicationStatus.REFERENCE_CHECK, PipelineStage.BACKGROUND_CHECK);
        when(applicationRepository.findById("app-1")).thenReturn(Optional.of(app));
        doThrow(new IllegalStateException("Cannot progress past Background Check stage."))
                .when(applicationLifecycleGuard)
                .requireTransitionPreconditions(any(), any(), any());

        assertThrows(IllegalStateException.class, () ->
                service.updateApplicationStatus("app-1", ApplicationStatus.OFFER_PENDING, "notes", "hr-1"));

        verify(applicationRepository, never()).save(any(Application.class));
    }

    @Test
    @DisplayName("A guard-approved transition still completes and persists as before")
    void guardApprovedTransitionStillSaves() {
        Application app = stored(ApplicationStatus.SUBMITTED, PipelineStage.APPLICATION_RECEIVED);
        when(applicationRepository.findById("app-1")).thenReturn(Optional.of(app));
        when(applicationRepository.save(any(Application.class))).thenAnswer(inv -> inv.getArgument(0));

        service.updateApplicationStatus("app-1", ApplicationStatus.SCREENING, "notes", "hr-1");

        verify(applicationRepository).save(any(Application.class));
    }
}
