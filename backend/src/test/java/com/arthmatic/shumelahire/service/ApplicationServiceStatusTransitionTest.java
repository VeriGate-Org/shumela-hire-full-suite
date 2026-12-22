package com.arthmatic.shumelahire.service;

import com.arthmatic.shumelahire.entity.Applicant;
import com.arthmatic.shumelahire.entity.Application;
import com.arthmatic.shumelahire.entity.ApplicationStatus;
import com.arthmatic.shumelahire.entity.PipelineStage;
import com.arthmatic.shumelahire.entity.PipelineTransition;
import com.arthmatic.shumelahire.entity.TransitionType;
import com.arthmatic.shumelahire.repository.ApplicantDataRepository;
import com.arthmatic.shumelahire.repository.ApplicationDataRepository;
import com.arthmatic.shumelahire.repository.PipelineTransitionDataRepository;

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
    @Mock private RequisitionTeamNotifier teamNotifier;
    @Mock private ApplicationLifecycleGuard applicationLifecycleGuard;
    @Mock private PipelineTransitionDataRepository pipelineTransitionRepository;

    private ApplicationService service;

    @BeforeEach
    void setUp() {
        service = new ApplicationService(applicationRepository, applicantRepository, auditLogService, notificationService);
        ReflectionTestUtils.setField(service, "applicationLifecycleGuard", applicationLifecycleGuard);
        ReflectionTestUtils.setField(service, "pipelineTransitionRepository", pipelineTransitionRepository);
        ReflectionTestUtils.setField(service, "teamNotifier", teamNotifier);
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

    /**
     * Register item #63 (IDC talent response): this endpoint moved {@code pipelineStage} without
     * ever writing the {@link PipelineTransition} row the pipeline analytics endpoints actually
     * read, so every dashboard built on top of it was reading a table real usage never populated.
     * These pin that a real stage move now writes one, with the real from/to stages and actor.
     */
    @Test
    @DisplayName("A real stage move writes a PipelineTransition naming the actor and the real from/to stages")
    void realStageMoveWritesAPipelineTransition() {
        Application app = stored(ApplicationStatus.REFERENCE_CHECK, PipelineStage.BACKGROUND_CHECK);
        when(applicationRepository.findById("app-1")).thenReturn(Optional.of(app));
        when(applicationRepository.save(any(Application.class))).thenAnswer(inv -> inv.getArgument(0));

        service.updateApplicationStatus("app-1", ApplicationStatus.OFFER_PENDING, "cleared", "hr-1");

        ArgumentCaptor<PipelineTransition> captor = ArgumentCaptor.forClass(PipelineTransition.class);
        verify(pipelineTransitionRepository).save(captor.capture());
        PipelineTransition transition = captor.getValue();
        assertEquals(PipelineStage.BACKGROUND_CHECK, transition.getFromStage());
        assertEquals(PipelineStage.OFFER_PREPARATION, transition.getToStage());
        assertEquals("hr-1", transition.getCreatedBy());
        assertEquals(TransitionType.PROGRESSION, transition.getTransitionType());
    }

    @Test
    @DisplayName("A rejection writes a PipelineTransition typed REJECTION, with the notes carried as the reason")
    void rejectionWritesAReasonedTransition() {
        Application app = stored(ApplicationStatus.INTERVIEW_SCHEDULED, PipelineStage.FIRST_INTERVIEW);
        when(applicationRepository.findById("app-1")).thenReturn(Optional.of(app));
        when(applicationRepository.save(any(Application.class))).thenAnswer(inv -> inv.getArgument(0));

        service.updateApplicationStatus("app-1", ApplicationStatus.REJECTED, "Not a culture fit", "hr-1");

        ArgumentCaptor<PipelineTransition> captor = ArgumentCaptor.forClass(PipelineTransition.class);
        verify(pipelineTransitionRepository).save(captor.capture());
        PipelineTransition transition = captor.getValue();
        assertEquals(TransitionType.REJECTION, transition.getTransitionType());
        assertEquals("Not a culture fit", transition.getReason());
    }

    @Test
    @DisplayName("A status update that doesn't move the pipeline stage writes no PipelineTransition")
    void noStageChangeWritesNoTransition() {
        // PANEL_INTERVIEW is a consistent stage for both INTERVIEW_SCHEDULED and
        // INTERVIEW_COMPLETED (StatusStageAlignment), so this status change is real but the stage
        // genuinely doesn't move — recruiters marking a panel interview done shouldn't demote the
        // application back to FIRST_INTERVIEW, and shouldn't fabricate a transition either.
        Application app = stored(ApplicationStatus.INTERVIEW_SCHEDULED, PipelineStage.PANEL_INTERVIEW);
        when(applicationRepository.findById("app-1")).thenReturn(Optional.of(app));
        when(applicationRepository.save(any(Application.class))).thenAnswer(inv -> inv.getArgument(0));

        service.updateApplicationStatus("app-1", ApplicationStatus.INTERVIEW_COMPLETED, "notes", "hr-1");

        assertEquals(PipelineStage.PANEL_INTERVIEW, app.getPipelineStage());
        verify(pipelineTransitionRepository, never()).save(any(PipelineTransition.class));
    }

    @Test
    @DisplayName("A status change is passed on to the requisition's team with the stage it came from")
    void statusChangeReachesTheTeam() {
        Application app = stored(ApplicationStatus.SCREENING, PipelineStage.PHONE_SCREENING);
        when(applicationRepository.findById("app-1")).thenReturn(Optional.of(app));
        when(applicationRepository.save(any(Application.class))).thenAnswer(inv -> inv.getArgument(0));

        service.updateApplicationStatus("app-1", ApplicationStatus.INTERVIEW_SCHEDULED, null, "hr-1");

        org.mockito.Mockito.verify(teamNotifier).candidateStatusChanged(
                app, PipelineStage.PHONE_SCREENING, ApplicationStatus.INTERVIEW_SCHEDULED);
    }
}
