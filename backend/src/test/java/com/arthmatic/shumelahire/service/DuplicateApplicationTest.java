package com.arthmatic.shumelahire.service;

import com.arthmatic.shumelahire.entity.Applicant;
import com.arthmatic.shumelahire.entity.Application;
import com.arthmatic.shumelahire.entity.ApplicationStatus;
import com.arthmatic.shumelahire.entity.PipelineStage;
import com.arthmatic.shumelahire.entity.PipelineTransition;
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
 * Marking one application as a duplicate of another.
 *
 * <p>Register #133. {@code PipelineStage.DUPLICATE} existed — order 94, terminal, counted by
 * {@code isRejected()} — and had no writer, exactly like {@code NO_SHOW} before register #131. What
 * stood in its place was an AI duplicate-detection panel, live for IDC in production, that had no
 * repository and therefore could not read the talent pool it offered to search; it answered "No
 * duplicate candidates detected." regardless. That is deleted; this replaces it with a record of a
 * duplicate a person actually found.
 *
 * <p>Two things make this different from a no-show, and both are pinned here:
 *
 * <ul>
 *   <li><b>The candidate hears nothing.</b> The stage maps to {@code ApplicationStatus.REJECTED},
 *       so the ordinary rejection email would have gone out — telling somebody they had been
 *       rejected when their other application is live and proceeding.</li>
 *   <li><b>It has to name the original.</b> A no-show is a fact about one record; a duplicate is a
 *       claim about two, and without the link the label is unfalsifiable.</li>
 * </ul>
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class DuplicateApplicationTest {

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
    private Application original;

    private Application applicationFor(String id, String applicantId, PipelineStage stage) {
        Applicant applicant = new Applicant();
        applicant.setId(applicantId);
        Application application = new Application();
        application.setId(id);
        application.setApplicant(applicant);
        application.setStatus(ApplicationStatus.SCREENING);
        application.setPipelineStage(stage);
        return application;
    }

    @BeforeEach
    void setUp() {
        duplicate = applicationFor("app-dup", "applicant-1", PipelineStage.PHONE_SCREENING);
        original = applicationFor("app-orig", "applicant-1", PipelineStage.FIRST_INTERVIEW);
        when(applicationRepository.findById("app-dup")).thenReturn(Optional.of(duplicate));
        when(applicationRepository.findById("app-orig")).thenReturn(Optional.of(original));
        when(pipelineTransitionRepository.save(any(PipelineTransition.class)))
                .thenAnswer(i -> i.getArgument(0));
    }

    @Test
    @DisplayName("A duplicate lands on the DUPLICATE stage, not the canonical REJECTED one")
    void landsOnTheDuplicateStage() {
        service.rejectApplication("app-dup", PipelineStage.DUPLICATE,
                "Second submission for the same post", null, "hr-1", "app-orig");

        // The stage is the whole point: it is what distinguishes a folded-up duplicate from a
        // candidate who was turned down.
        assertEquals(PipelineStage.DUPLICATE, duplicate.getPipelineStage());
        assertEquals(ApplicationStatus.REJECTED, duplicate.getStatus());
    }

    @Test
    @DisplayName("The original is recorded, so the claim can be checked")
    void theOriginalIsRecorded() {
        service.rejectApplication("app-dup", PipelineStage.DUPLICATE,
                "Second submission for the same post", null, "hr-1", "app-orig");

        assertEquals("app-orig", duplicate.getDuplicateOfApplicationId());
    }

    @Test
    @DisplayName("The candidate is told nothing — they have not been rejected")
    void theCandidateHearsNothing() {
        service.rejectApplication("app-dup", PipelineStage.DUPLICATE,
                "Second submission for the same post", null, "hr-1", "app-orig");

        // This is the test that would have caught the wrong email. Their other application is live.
        verify(notificationService, never()).notifyApplicationRejected(any(Application.class));
        verify(notificationService, never()).notifyPipelineStageChanged(any(), anyString(), anyString());
        // The team still hears, because somebody moved a candidate.
        verify(teamNotifier).candidateMoved(any(), any(), any());
    }

    @Test
    @DisplayName("An ordinary rejection still emails the candidate, so only duplicates are silent")
    void anOrdinaryRejectionStillNotifies() {
        service.rejectApplication("app-dup", PipelineStage.REJECTED,
                "Did not meet the minimum requirement", null, "hr-1");

        verify(notificationService).notifyApplicationRejected(duplicate);
    }

    @Test
    @DisplayName("Marking a duplicate without naming the original is refused")
    void theOriginalIsRequired() {
        IllegalArgumentException thrown = assertThrows(IllegalArgumentException.class, () ->
                service.rejectApplication("app-dup", PipelineStage.DUPLICATE,
                        "Second submission", null, "hr-1", null));

        assertTrue(thrown.getMessage().contains("requires the application it duplicates"),
                thrown.getMessage());
        verify(applicationRepository, never()).save(any(Application.class));
    }

    @Test
    @DisplayName("An application cannot be a duplicate of itself")
    void noSelfReference() {
        assertThrows(IllegalArgumentException.class, () ->
                service.rejectApplication("app-dup", PipelineStage.DUPLICATE,
                        "Second submission", null, "hr-1", "app-dup"));

        verify(applicationRepository, never()).save(any(Application.class));
    }

    @Test
    @DisplayName("An application cannot be a duplicate of a different candidate's application")
    void noCrossApplicantDuplicates() {
        Application someoneElse = applicationFor("app-other", "applicant-2", PipelineStage.FIRST_INTERVIEW);
        when(applicationRepository.findById("app-other")).thenReturn(Optional.of(someoneElse));

        IllegalArgumentException thrown = assertThrows(IllegalArgumentException.class, () ->
                service.rejectApplication("app-dup", PipelineStage.DUPLICATE,
                        "Second submission", null, "hr-1", "app-other"));

        // Recording this would quietly end a live candidacy against an unrelated person's record.
        assertTrue(thrown.getMessage().contains("same"), thrown.getMessage());
        verify(applicationRepository, never()).save(any(Application.class));
    }

    @Test
    @DisplayName("A named original that does not exist is refused")
    void theOriginalMustExist() {
        when(applicationRepository.findById("app-ghost")).thenReturn(Optional.empty());

        assertThrows(IllegalArgumentException.class, () ->
                service.rejectApplication("app-dup", PipelineStage.DUPLICATE,
                        "Second submission", null, "hr-1", "app-ghost"));
    }

    @Test
    @DisplayName("An original cannot be named on an ordinary rejection")
    void theLinkIsOnlyForDuplicates() {
        IllegalArgumentException thrown = assertThrows(IllegalArgumentException.class, () ->
                service.rejectApplication("app-dup", PipelineStage.REJECTED,
                        "Not suitable", null, "hr-1", "app-orig"));

        assertTrue(thrown.getMessage().contains("only be named when marking a duplicate"),
                thrown.getMessage());
    }

    @Test
    @DisplayName("An ordinary rejection records no duplicate link")
    void ordinaryRejectionsCarryNoLink() {
        service.rejectApplication("app-dup", PipelineStage.REJECTED,
                "Not suitable", null, "hr-1");

        assertNull(duplicate.getDuplicateOfApplicationId());
    }
}
