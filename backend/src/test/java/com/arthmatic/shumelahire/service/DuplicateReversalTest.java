package com.arthmatic.shumelahire.service;

import com.arthmatic.shumelahire.entity.Applicant;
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

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Undoing a duplicate marking.
 *
 * <p>Register #136, on IDC's decision that this ending should be reversible. It is the only one
 * that is — an ordinary rejection stays terminal, which is the point of register #126. The
 * difference is that closing a duplicate follows an administrative judgement rather than an
 * assessment one, so a mis-click ends a candidacy over a clerical error.
 *
 * <p>No "previous status" field was added: {@code moveApplicationToStage} already writes a
 * {@link PipelineTransition} carrying the stage the application came from, so the reversal reads
 * the most recent move into {@code DUPLICATE} and restores that.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class DuplicateReversalTest {

    @Mock private PipelineTransitionDataRepository pipelineTransitionRepository;
    @Mock private ApplicationDataRepository applicationRepository;
    @Mock private OfferDataRepository offerRepository;
    @Mock private InterviewDataRepository interviewRepository;
    @Mock private ApplicationLifecycleGuard applicationLifecycleGuard;
    @Mock private AuditLogService auditLogService;
    @Mock private NotificationService notificationService;
    @Mock private RequisitionTeamNotifier teamNotifier;

    @InjectMocks private PipelineService service;

    private Application duplicate;

    @BeforeEach
    void setUp() {
        Applicant applicant = new Applicant();
        applicant.setId("applicant-1");
        duplicate = new Application();
        duplicate.setId("app-dup");
        duplicate.setApplicant(applicant);
        duplicate.setStatus(ApplicationStatus.REJECTED);
        duplicate.setPipelineStage(PipelineStage.DUPLICATE);
        duplicate.setDuplicateOfApplicationId("app-orig");
        duplicate.setRejectionReason("Applied twice to the same post");

        when(applicationRepository.findById("app-dup")).thenReturn(Optional.of(duplicate));
        when(applicationRepository.save(any(Application.class))).thenAnswer(i -> i.getArgument(0));
        when(pipelineTransitionRepository.save(any(PipelineTransition.class)))
                .thenAnswer(i -> i.getArgument(0));

        PipelineTransition intoDuplicate = new PipelineTransition(duplicate,
                PipelineStage.PANEL_INTERVIEW, PipelineStage.DUPLICATE, TransitionType.REJECTION, "hr-1");
        when(pipelineTransitionRepository.findByApplicationIdOrderByCreatedAtDesc("app-dup"))
                .thenReturn(List.of(intoDuplicate));
    }

    @Test
    @DisplayName("The application goes back to the stage it was at before it was closed")
    void itRestoresTheStageItCameFrom() {
        service.reverseDuplicate("app-dup", "Marked in error — different candidate", "admin-1");

        assertEquals(PipelineStage.PANEL_INTERVIEW, duplicate.getPipelineStage());
    }

    @Test
    @DisplayName("The status is derived from the restored stage, not left terminal")
    void theStatusIsNoLongerRejected() {
        service.reverseDuplicate("app-dup", "Marked in error", "admin-1");

        // statusAfterMove returns what it is given when that status is terminal, so passing the
        // current REJECTED would have moved the stage and left the application rejected — restored
        // on the board and still ended underneath.
        assertEquals(ApplicationStatus.INTERVIEW_SCHEDULED, duplicate.getStatus());
    }

    @Test
    @DisplayName("The withdrawn claim is cleared, link and reason both")
    void theClaimIsWithdrawn() {
        service.reverseDuplicate("app-dup", "Marked in error", "admin-1");

        assertNull(duplicate.getDuplicateOfApplicationId(),
                "leaving the link would keep asserting a relationship that has been withdrawn");
        assertNull(duplicate.getRejectionReason());
    }

    @Test
    @DisplayName("A reason is required, as for every other ending and un-ending since #126")
    void aReasonIsRequired() {
        assertThrows(IllegalArgumentException.class,
                () -> service.reverseDuplicate("app-dup", null, "admin-1"));
        assertThrows(IllegalArgumentException.class,
                () -> service.reverseDuplicate("app-dup", "   ", "admin-1"));

        verify(applicationRepository, never()).save(any(Application.class));
    }

    @Test
    @DisplayName("This is not a general un-reject — an ordinary rejection stays terminal")
    void anOrdinaryRejectionCannotBeReversed() {
        duplicate.setPipelineStage(PipelineStage.REJECTED);

        IllegalStateException thrown = assertThrows(IllegalStateException.class,
                () -> service.reverseDuplicate("app-dup", "Changed our minds", "admin-1"));

        assertTrue(thrown.getMessage().contains("marked as a duplicate"), thrown.getMessage());
        verify(applicationRepository, never()).save(any(Application.class));
    }

    @Test
    @DisplayName("The candidate is told nothing — they were never told it closed")
    void theCandidateHearsNothing() {
        service.reverseDuplicate("app-dup", "Marked in error", "admin-1");

        verify(notificationService, never()).notifyApplicationRejected(any(Application.class));
        verify(notificationService, never()).notifyPipelineStageChanged(any(), anyString(), anyString());
    }

    @Test
    @DisplayName("The reversal is audited as its own action, naming where it was restored to")
    void itIsAudited() {
        service.reverseDuplicate("app-dup", "Marked in error", "admin-1");

        verify(auditLogService).logUserAction(
                org.mockito.ArgumentMatchers.eq("admin-1"),
                org.mockito.ArgumentMatchers.eq("DUPLICATE_REVERSED"),
                org.mockito.ArgumentMatchers.eq("APPLICATION"),
                org.mockito.ArgumentMatchers.eq("app-dup"),
                org.mockito.ArgumentMatchers.contains("Panel Interview"));
    }

    @Test
    @DisplayName("A duplicate with no recorded history is restored to the start, not left closed")
    void missingHistoryStillRestores() {
        when(pipelineTransitionRepository.findByApplicationIdOrderByCreatedAtDesc("app-dup"))
                .thenReturn(List.of());

        service.reverseDuplicate("app-dup", "Marked in error", "admin-1");

        // Refusing on a technicality would leave a candidacy closed that somebody has decided was
        // closed wrongly. The start is recoverable; the closure is not.
        assertEquals(PipelineStage.APPLICATION_RECEIVED, duplicate.getPipelineStage());
        assertEquals(ApplicationStatus.SUBMITTED, duplicate.getStatus());
    }
}
