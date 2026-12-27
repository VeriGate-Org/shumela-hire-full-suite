package com.arthmatic.shumelahire.service;

import com.arthmatic.shumelahire.entity.Application;
import com.arthmatic.shumelahire.entity.ApplicationStatus;
import com.arthmatic.shumelahire.entity.PipelineStage;
import com.arthmatic.shumelahire.entity.PipelineTransition;
import com.arthmatic.shumelahire.entity.TransitionType;
import com.arthmatic.shumelahire.repository.ApplicationDataRepository;
import com.arthmatic.shumelahire.repository.InterviewDataRepository;
import com.arthmatic.shumelahire.repository.OfferDataRepository;
import com.arthmatic.shumelahire.repository.PipelineTransitionDataRepository;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * No dedicated test existed for {@code moveApplicationToStage} before this — these pin that it
 * still consults {@link ApplicationLifecycleGuard} after the dual-write-path fix moved the
 * background-check gate (and added the new shortlist/interview-outcome gates) out of this class's
 * own inline block and into the shared guard.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class PipelineServiceTest {

    @Mock private PipelineTransitionDataRepository pipelineTransitionRepository;
    @Mock private ApplicationDataRepository applicationRepository;
    @Mock private OfferDataRepository offerRepository;
    @Mock private InterviewDataRepository interviewRepository;
    @Mock private ApplicationLifecycleGuard applicationLifecycleGuard;
    @Mock private AuditLogService auditLogService;
    @Mock private NotificationService notificationService;
    @Mock private RequisitionTeamNotifier teamNotifier;

    @InjectMocks
    private PipelineService service;

    private Application application;

    @BeforeEach
    void setUp() {
        application = new Application();
        application.setId("app-1");
        application.setPipelineStage(PipelineStage.BACKGROUND_CHECK);
        when(pipelineTransitionRepository.save(any(PipelineTransition.class))).thenAnswer(inv -> inv.getArgument(0));
    }

    @Test
    @DisplayName("A real move consults the guard with the actual current and target stages, then persists")
    void movePersistsAfterGuardApproves() {
        PipelineTransition result = service.moveApplicationToStage(
                application, PipelineStage.OFFER_PREPARATION, TransitionType.PROGRESSION,
                "cleared", null, "hr-1", false, null);

        assertNotNull(result);
        verify(applicationLifecycleGuard).requireTransitionPreconditions(
                application, PipelineStage.BACKGROUND_CHECK, PipelineStage.OFFER_PREPARATION);
        verify(applicationRepository).save(application);
        assertEquals(PipelineStage.OFFER_PREPARATION, application.getPipelineStage());
    }

    @Test
    @DisplayName("A board move takes the status with it, so lists and counts by status follow")
    void statusFollowsTheMove() {
        application.setStatus(ApplicationStatus.SUBMITTED);
        service.moveApplicationToStage(application, PipelineStage.OFFER_PREPARATION, TransitionType.PROGRESSION,
                "cleared", null, "hr-1", false, null);
        assertEquals(ApplicationStatus.OFFER_PENDING, application.getStatus());
        verify(notificationService, never()).notifyStatusChange(any(), any());

        service.moveApplicationToStage(application, PipelineStage.WITHDRAWN, TransitionType.WITHDRAWAL,
                "took another job", null, "hr-1", false, null);
        assertEquals(ApplicationStatus.WITHDRAWN, application.getStatus());
        assertNotNull(application.getWithdrawnAt());
        assertEquals("took another job", application.getWithdrawalReason());
    }

    @Test
    @DisplayName("A guard refusal blocks the move outright — nothing is saved, no notification is sent")
    void guardRefusalBlocksTheMove() {
        doThrow(new IllegalStateException("Cannot progress past Background Check stage."))
                .when(applicationLifecycleGuard)
                .requireTransitionPreconditions(any(), any(), any());

        assertThrows(IllegalStateException.class, () -> service.moveApplicationToStage(
                application, PipelineStage.OFFER_PREPARATION, TransitionType.PROGRESSION,
                "cleared", null, "hr-1", false, null));

        verify(applicationRepository, never()).save(any(Application.class));
        verifyNoInteractions(notificationService);
    }

    @Test
    @DisplayName("An out-of-order jump to a non-terminal stage is refused before the guard is even consulted")
    void outOfOrderJumpNeverReachesTheGuard() {
        application.setPipelineStage(PipelineStage.APPLICATION_RECEIVED);

        assertThrows(IllegalStateException.class, () -> service.moveApplicationToStage(
                application, PipelineStage.BACKGROUND_CHECK, TransitionType.PROGRESSION,
                null, null, "hr-1", false, null));

        verifyNoInteractions(applicationLifecycleGuard);
    }

    @Test
    @DisplayName("Rejecting is routed through notifyApplicationRejected, not the generic stage-changed notification")
    void rejectionNotifiesRejection() {
        service.moveApplicationToStage(
                application, PipelineStage.REJECTED, TransitionType.REJECTION,
                "adverse finding", null, "hr-1", false, null);

        verify(notificationService).notifyApplicationRejected(application);
        verify(notificationService, never()).notifyPipelineStageChanged(any(), any(), any());
    }

    @Test
    @DisplayName("A move is passed on to the requisition's team")
    void moveReachesTheTeam() {
        service.moveApplicationToStage(application, PipelineStage.OFFER_PREPARATION, TransitionType.PROGRESSION,
                "cleared", null, "hr-1", false, null);
        verify(teamNotifier).candidateMoved(application, PipelineStage.BACKGROUND_CHECK, PipelineStage.OFFER_PREPARATION);
    }

    /**
     * Register #126: the reason used to be recorded only when the move also changed the status.
     *
     * <p>{@code alignStatus} returned early whenever the computed status matched the current one,
     * and the reason assignment sat <em>after</em> that return.
     *
     * <p>Narrower than it first looked: {@code moveApplicationToStage} refuses a same-stage move
     * outright, so the everyday "reject something already rejected" never reaches here. What does
     * reach it is an application already holding the terminal <em>status</em> while still sitting at
     * an earlier <em>stage</em> — the stage move is legal, the status does not change, and the
     * reason was silently dropped while the call reported success.
     */
    @Test
    @DisplayName("A rejection records its reason even when the status was already REJECTED")
    void reasonIsKeptWhenTheStatusDoesNotMove() {
        application.setStatus(ApplicationStatus.REJECTED);
        application.setPipelineStage(PipelineStage.FIRST_INTERVIEW);

        service.moveApplicationToStage(application, PipelineStage.REJECTED, TransitionType.REJECTION,
                "Withdrew from the process", null, "hr-1", false, null);

        assertEquals("Withdrew from the process", application.getRejectionReason());
    }

    @Test
    @DisplayName("A second withdrawal keeps the time the candidacy actually ended")
    void withdrawnAtIsStampedOnceOnly() {
        application.setStatus(ApplicationStatus.WITHDRAWN);
        application.setPipelineStage(PipelineStage.FIRST_INTERVIEW);
        java.time.LocalDateTime originally = java.time.LocalDateTime.now().minusDays(4);
        application.setWithdrawnAt(originally);

        service.moveApplicationToStage(application, PipelineStage.WITHDRAWN, TransitionType.WITHDRAWAL,
                "Confirmed by email", null, "hr-1", false, null);

        // Re-stamping would replace the moment the candidacy ended with the moment somebody
        // repeated the instruction.
        assertEquals(originally, application.getWithdrawnAt());
        assertEquals("Confirmed by email", application.getWithdrawalReason());
    }

    @Test
    @DisplayName("A move with no reason leaves an existing one alone rather than nulling it")
    void anAbsentReasonDoesNotEraseTheStoredOne() {
        application.setStatus(ApplicationStatus.REJECTED);
        application.setPipelineStage(PipelineStage.FIRST_INTERVIEW);
        application.setRejectionReason("Did not meet the minimum requirement");

        service.moveApplicationToStage(application, PipelineStage.REJECTED, TransitionType.REJECTION,
                null, null, "hr-1", false, null);

        assertEquals("Did not meet the minimum requirement", application.getRejectionReason());
    }
}
