package com.arthmatic.shumelahire.service;

import com.arthmatic.shumelahire.entity.Application;
import com.arthmatic.shumelahire.entity.BackgroundCheck;
import com.arthmatic.shumelahire.entity.BackgroundCheckResult;
import com.arthmatic.shumelahire.entity.BackgroundCheckStatus;
import com.arthmatic.shumelahire.entity.Interview;
import com.arthmatic.shumelahire.entity.InterviewStatus;
import com.arthmatic.shumelahire.entity.JobPosting;
import com.arthmatic.shumelahire.entity.PipelineStage;
import com.arthmatic.shumelahire.entity.ShortlistApprovalStatus;
import com.arthmatic.shumelahire.entity.ShortlistScore;
import com.arthmatic.shumelahire.repository.BackgroundCheckDataRepository;
import com.arthmatic.shumelahire.repository.InterviewDataRepository;
import com.arthmatic.shumelahire.repository.ShortlistScoreDataRepository;
import com.fasterxml.jackson.databind.ObjectMapper;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Every rule {@link ApplicationLifecycleGuard} enforces, in isolation — this is the single shared
 * gate closing the dual-write-path hole (the pipeline board's move endpoint vs. the application
 * record page's status endpoint) plus seven action-level gaps found by audit.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class ApplicationLifecycleGuardTest {

    @Mock
    private InterviewDataRepository interviewRepository;

    @Mock
    private ShortlistScoreDataRepository shortlistScoreRepository;

    @Mock
    private ApplicationJobPostingResolver jobPostingResolver;

    @Mock
    private BackgroundCheckDataRepository backgroundCheckRepository;

    @Mock
    private BackgroundCheckService backgroundCheckService;

    @Mock
    private ReferenceCheckService referenceCheckService;

    @Mock
    private PsychometricAssessmentService psychometricAssessmentService;

    @Mock
    private DelinquentRegisterService delinquentRegisterService;

    @InjectMocks
    private ApplicationLifecycleGuard guard;

    private Application application;

    @BeforeEach
    void setUp() {
        application = new Application();
        application.setId("app-1");
    }

    private void stage(PipelineStage stage) {
        application.setPipelineStage(stage);
    }

    // ── requireNotTerminal ──────────────────────────────

    @Test
    @DisplayName("requireNotTerminal refuses once the application has reached a terminal stage")
    void requireNotTerminalRefusesTerminal() {
        stage(PipelineStage.WITHDRAWN);

        IllegalStateException ex = assertThrows(IllegalStateException.class,
                () -> guard.requireNotTerminal(application, "shortlist"));
        assertTrue(ex.getMessage().contains("terminal"));
    }

    @Test
    @DisplayName("requireNotTerminal passes for any active stage")
    void requireNotTerminalPassesActive() {
        stage(PipelineStage.PHONE_SCREENING);

        assertDoesNotThrow(() -> guard.requireNotTerminal(application, "shortlist"));
    }

    // ── requireStageWithin ──────────────────────────────

    @Test
    @DisplayName("requireStageWithin refuses below the minimum stage")
    void requireStageWithinRefusesBelowMin() {
        stage(PipelineStage.APPLICATION_RECEIVED);

        assertThrows(IllegalStateException.class, () -> guard.requireStageWithin(
                application, PipelineStage.FINAL_INTERVIEW, PipelineStage.BACKGROUND_CHECK,
                "initiate a background check"));
    }

    @Test
    @DisplayName("requireStageWithin refuses above the maximum stage")
    void requireStageWithinRefusesAboveMax() {
        stage(PipelineStage.OFFER_PREPARATION);

        assertThrows(IllegalStateException.class, () -> guard.requireStageWithin(
                application, PipelineStage.FINAL_INTERVIEW, PipelineStage.BACKGROUND_CHECK,
                "initiate a background check"));
    }

    @Test
    @DisplayName("requireStageWithin passes anywhere inside the range, inclusive of both ends")
    void requireStageWithinPassesInsideRange() {
        stage(PipelineStage.REFERENCE_CHECK);

        assertDoesNotThrow(() -> guard.requireStageWithin(
                application, PipelineStage.FINAL_INTERVIEW, PipelineStage.BACKGROUND_CHECK,
                "initiate a background check"));
    }

    @Test
    @DisplayName("requireStageWithin refuses a terminal application even if nominally in range — this is exactly the user's example: an interview can't be scheduled once already at Offer stage, but the terminal check also closes the equally-wrong case of a withdrawn/rejected candidate")
    void requireStageWithinRefusesTerminalRegardlessOfOrder() {
        stage(PipelineStage.REJECTED);

        assertThrows(IllegalStateException.class, () -> guard.requireStageWithin(
                application, PipelineStage.APPLICATION_RECEIVED, PipelineStage.FINAL_INTERVIEW,
                "schedule an interview"));
    }

    // ── canTransitionWithin (the non-throwing half, for eligibility display) ──────────────────────────────

    @Test
    @DisplayName("canTransitionWithin reports false below the minimum stage, matching requireStageWithin's refusal")
    void canTransitionWithinFalseBelowMin() {
        stage(PipelineStage.APPLICATION_RECEIVED);

        assertFalse(guard.canTransitionWithin(
                application, PipelineStage.REFERENCE_CHECK, PipelineStage.OFFER_NEGOTIATION));
    }

    @Test
    @DisplayName("canTransitionWithin reports true anywhere inside the range, inclusive of both ends")
    void canTransitionWithinTrueInsideRange() {
        stage(PipelineStage.REFERENCE_CHECK);
        assertTrue(guard.canTransitionWithin(
                application, PipelineStage.REFERENCE_CHECK, PipelineStage.OFFER_NEGOTIATION));

        stage(PipelineStage.OFFER_NEGOTIATION);
        assertTrue(guard.canTransitionWithin(
                application, PipelineStage.REFERENCE_CHECK, PipelineStage.OFFER_NEGOTIATION));
    }

    @Test
    @DisplayName("canTransitionWithin reports false once the application is terminal, even if nominally in range")
    void canTransitionWithinFalseWhenTerminal() {
        stage(PipelineStage.REJECTED);

        assertFalse(guard.canTransitionWithin(
                application, PipelineStage.APPLICATION_RECEIVED, PipelineStage.HIRED));
    }

    @Test
    @DisplayName("canTransitionWithin reports false rather than throwing when there is no stage at all")
    void canTransitionWithinFalseWhenStageAbsent() {
        stage(null);

        assertFalse(guard.canTransitionWithin(
                application, PipelineStage.APPLICATION_RECEIVED, PipelineStage.HIRED));
    }

    // ── requireTransitionPreconditions: shortlist ──────────────────────────────

    /** A shortlisted candidate defaults to already-approved — most existing tests here are about
     *  whether shortlisted-at-all gates entry, not the approval dimension specifically. */
    private ShortlistScore scoreWith(boolean shortlisted) {
        return scoreWith(shortlisted, shortlisted ? ShortlistApprovalStatus.APPROVED : null);
    }

    private ShortlistScore scoreWith(boolean shortlisted, ShortlistApprovalStatus approvalStatus) {
        ShortlistScore score = new ShortlistScore();
        score.setIsShortlisted(shortlisted);
        score.setApprovalStatus(approvalStatus);
        return score;
    }

    @Test
    @DisplayName("Entering an interview stage from screening is refused when the candidate was never shortlisted")
    void refusesEnteringInterviewWithoutShortlist() {
        when(shortlistScoreRepository.findByApplicationId("app-1"))
                .thenReturn(Optional.of(scoreWith(false)));

        IllegalStateException ex = assertThrows(IllegalStateException.class, () ->
                guard.requireTransitionPreconditions(application, PipelineStage.PHONE_SCREENING, PipelineStage.FIRST_INTERVIEW));

        assertTrue(ex.getMessage().contains("shortlisted"));
    }

    @Test
    @DisplayName("Entering an interview stage succeeds once the candidate is shortlisted and approved")
    void allowsEnteringInterviewWhenShortlisted() {
        when(shortlistScoreRepository.findByApplicationId("app-1"))
                .thenReturn(Optional.of(scoreWith(true)));

        assertDoesNotThrow(() ->
                guard.requireTransitionPreconditions(application, PipelineStage.PHONE_SCREENING, PipelineStage.FIRST_INTERVIEW));
    }

    @Test
    @DisplayName("Entering an interview stage is refused while the shortlist is still pending Hiring Manager approval")
    void refusesEnteringInterviewWhenApprovalPending() {
        when(shortlistScoreRepository.findByApplicationId("app-1"))
                .thenReturn(Optional.of(scoreWith(true, ShortlistApprovalStatus.PENDING_APPROVAL)));

        IllegalStateException ex = assertThrows(IllegalStateException.class, () ->
                guard.requireTransitionPreconditions(application, PipelineStage.PHONE_SCREENING, PipelineStage.FIRST_INTERVIEW));

        assertTrue(ex.getMessage().contains("approved"));
    }

    @Test
    @DisplayName("Entering an interview stage is refused if the shortlist was rejected, even if isShortlisted is somehow still true")
    void refusesEnteringInterviewWhenRejected() {
        when(shortlistScoreRepository.findByApplicationId("app-1"))
                .thenReturn(Optional.of(scoreWith(true, ShortlistApprovalStatus.REJECTED)));

        assertThrows(IllegalStateException.class, () ->
                guard.requireTransitionPreconditions(application, PipelineStage.PHONE_SCREENING, PipelineStage.FIRST_INTERVIEW));
    }

    @Test
    @DisplayName("No score on record at all (never scored) is treated the same as not shortlisted")
    void noScoreOnRecordIsNotShortlisted() {
        when(shortlistScoreRepository.findByApplicationId("app-1")).thenReturn(Optional.empty());

        assertThrows(IllegalStateException.class, () ->
                guard.requireTransitionPreconditions(application, PipelineStage.PHONE_SCREENING, PipelineStage.FIRST_INTERVIEW));
    }

    @Test
    @DisplayName("Moving between two interview stages never triggers the shortlist check again")
    void movingWithinInterviewStagesSkipsShortlistCheck() {
        assertDoesNotThrow(() ->
                guard.requireTransitionPreconditions(application, PipelineStage.FIRST_INTERVIEW, PipelineStage.TECHNICAL_ASSESSMENT));

        verifyNoInteractions(shortlistScoreRepository);
    }

    // ── requireTransitionPreconditions: interview outcome ──────────────────────────────

    @Test
    @DisplayName("Leaving the last interview stage for Reference Check is refused without a completed interview on record")
    void refusesLeavingInterviewWithoutCompletedInterview() {
        when(interviewRepository.findByApplicationId("app-1")).thenReturn(List.of());

        IllegalStateException ex = assertThrows(IllegalStateException.class, () ->
                guard.requireTransitionPreconditions(application, PipelineStage.FINAL_INTERVIEW, PipelineStage.REFERENCE_CHECK));

        assertTrue(ex.getMessage().contains("interview"));
    }

    @Test
    @DisplayName("Leaving an interview stage succeeds once at least one interview is COMPLETED")
    void allowsLeavingInterviewWithCompletedInterview() {
        Interview completed = new Interview();
        completed.setStatus(InterviewStatus.COMPLETED);
        when(interviewRepository.findByApplicationId("app-1")).thenReturn(List.of(completed));

        assertDoesNotThrow(() ->
                guard.requireTransitionPreconditions(application, PipelineStage.FINAL_INTERVIEW, PipelineStage.REFERENCE_CHECK));
    }

    @Test
    @DisplayName("A merely scheduled (not completed) interview does not satisfy the gate")
    void scheduledOnlyInterviewDoesNotSatisfyGate() {
        Interview scheduled = new Interview();
        scheduled.setStatus(InterviewStatus.SCHEDULED);
        when(interviewRepository.findByApplicationId("app-1")).thenReturn(List.of(scheduled));

        assertThrows(IllegalStateException.class, () ->
                guard.requireTransitionPreconditions(application, PipelineStage.FINAL_INTERVIEW, PipelineStage.REFERENCE_CHECK));
    }

    @Test
    @DisplayName("Rejecting or withdrawing out of an interview stage is never blocked by a missing interview outcome")
    void rejectingOutOfInterviewNeverBlocked() {
        assertDoesNotThrow(() ->
                guard.requireTransitionPreconditions(application, PipelineStage.FIRST_INTERVIEW, PipelineStage.REJECTED));

        verifyNoInteractions(interviewRepository);
    }

    // ── requireTransitionPreconditions: background-check completion (existing rule, reused) ──────────────────────────────

    @Test
    @DisplayName("Leaving Background Check for Offer Preparation still enforces required checks, delegating to the configured provider")
    void stillEnforcesBackgroundChecksViaProvider() {
        doThrow(new IllegalStateException("Cannot progress past Background Check stage. ..."))
                .when(backgroundCheckService).enforceBackgroundCheckCompletion(application);

        assertThrows(IllegalStateException.class, () ->
                guard.requireTransitionPreconditions(application, PipelineStage.BACKGROUND_CHECK, PipelineStage.OFFER_PREPARATION));

        verify(backgroundCheckService).enforceBackgroundCheckCompletion(application);
    }

    @Test
    @DisplayName("Rejecting out of Background Check is never blocked by outstanding checks — that is exactly why you'd reject")
    void rejectingOutOfBackgroundCheckNeverBlocked() {
        assertDoesNotThrow(() ->
                guard.requireTransitionPreconditions(application, PipelineStage.BACKGROUND_CHECK, PipelineStage.REJECTED));

        verifyNoInteractions(backgroundCheckService);
    }

    @Test
    @DisplayName("When no background-check provider bean is configured, falls back to the same in-house check the codebase ran standalone before this guard existed")
    void fallsBackWhenProviderBeanAbsent() {
        ReflectionTestUtils.setField(guard, "backgroundCheckService", null);
        ReflectionTestUtils.setField(guard, "objectMapper", new ObjectMapper());

        JobPosting posting = new JobPosting();
        posting.setEnforceCheckCompletion(true);
        posting.setRequiredCheckTypes("[\"ID_VERIFICATION\"]");
        when(jobPostingResolver.resolve(application)).thenReturn(Optional.of(posting));
        when(backgroundCheckRepository.findByApplicationIdOrderByCreatedAtDesc("app-1")).thenReturn(List.of());

        IllegalStateException ex = assertThrows(IllegalStateException.class, () ->
                guard.requireTransitionPreconditions(application, PipelineStage.BACKGROUND_CHECK, PipelineStage.OFFER_PREPARATION));

        assertTrue(ex.getMessage().contains("ID_VERIFICATION"));
    }

    @Test
    @DisplayName("Fallback path passes once the required check type is on record as COMPLETED/CLEAR")
    void fallbackPassesWhenChecksClear() {
        ReflectionTestUtils.setField(guard, "backgroundCheckService", null);
        ReflectionTestUtils.setField(guard, "objectMapper", new ObjectMapper());

        JobPosting posting = new JobPosting();
        posting.setEnforceCheckCompletion(true);
        posting.setRequiredCheckTypes("[\"ID_VERIFICATION\"]");
        when(jobPostingResolver.resolve(application)).thenReturn(Optional.of(posting));

        BackgroundCheck clear = new BackgroundCheck();
        clear.setStatus(BackgroundCheckStatus.COMPLETED);
        clear.setOverallResult(BackgroundCheckResult.CLEAR);
        clear.setCheckTypes("[\"ID_VERIFICATION\"]");
        when(backgroundCheckRepository.findByApplicationIdOrderByCreatedAtDesc("app-1")).thenReturn(List.of(clear));

        assertDoesNotThrow(() ->
                guard.requireTransitionPreconditions(application, PipelineStage.BACKGROUND_CHECK, PipelineStage.OFFER_PREPARATION));
    }

    @Test
    @DisplayName("Transitions that don't touch the checks stages never consult the background-check gate at all")
    void unrelatedTransitionsSkipBackgroundCheckGate() {
        assertDoesNotThrow(() ->
                guard.requireTransitionPreconditions(application, PipelineStage.INITIAL_SCREENING, PipelineStage.PHONE_SCREENING));

        verifyNoInteractions(backgroundCheckService, jobPostingResolver, backgroundCheckRepository, referenceCheckService,
                psychometricAssessmentService, delinquentRegisterService);
    }

    // ── requireTransitionPreconditions: reference-check completion (register #82, independent of DOTS) ──────────────────────────────

    @Test
    @DisplayName("Moving within the Checks group (Reference Check to Background Check itself) never triggers any of the four gates — only leaving the whole group does")
    void movingWithinChecksGroupNeverTriggersEitherGate() {
        assertDoesNotThrow(() ->
                guard.requireTransitionPreconditions(application, PipelineStage.REFERENCE_CHECK, PipelineStage.BACKGROUND_CHECK));

        verifyNoInteractions(referenceCheckService, backgroundCheckService, psychometricAssessmentService, delinquentRegisterService);
    }

    @Test
    @DisplayName("Leaving Reference Check for Offer Preparation (skipping past Background Check) enforces the independent reference-check gate")
    void enforcesReferenceCheckGateLeavingReferenceCheckStage() {
        doThrow(new IllegalStateException("Cannot progress — 1 of 2 required reference checks completed."))
                .when(referenceCheckService).enforceReferenceCheckCompletion(application);

        assertThrows(IllegalStateException.class, () ->
                guard.requireTransitionPreconditions(application, PipelineStage.REFERENCE_CHECK, PipelineStage.OFFER_PREPARATION));

        verify(referenceCheckService).enforceReferenceCheckCompletion(application);
    }

    @Test
    @DisplayName("All four checks gates fire together on a move that skips both checks stages at once")
    void bothGatesFireTogetherOnASkippedTransition() {
        assertDoesNotThrow(() ->
                guard.requireTransitionPreconditions(application, PipelineStage.REFERENCE_CHECK, PipelineStage.OFFER_PREPARATION));

        verify(backgroundCheckService).enforceBackgroundCheckCompletion(application);
        verify(referenceCheckService).enforceReferenceCheckCompletion(application);
        verify(psychometricAssessmentService).enforcePsychometricCompletion(application);
        verify(delinquentRegisterService).enforceDelinquentCheckCompletion(application);
    }

    // ── requireTransitionPreconditions: psychometric and delinquent-register completion (register #84) ──────────────────────────────

    @Test
    @DisplayName("Leaving Reference Check for Offer Preparation enforces the independent psychometric gate")
    void enforcesPsychometricGateLeavingChecksGroup() {
        doThrow(new IllegalStateException("Cannot progress — this requisition requires a completed psychometric assessment."))
                .when(psychometricAssessmentService).enforcePsychometricCompletion(application);

        assertThrows(IllegalStateException.class, () ->
                guard.requireTransitionPreconditions(application, PipelineStage.REFERENCE_CHECK, PipelineStage.OFFER_PREPARATION));

        verify(psychometricAssessmentService).enforcePsychometricCompletion(application);
    }

    @Test
    @DisplayName("Leaving Reference Check for Offer Preparation enforces the independent delinquent-register gate")
    void enforcesDelinquentGateLeavingChecksGroup() {
        doThrow(new IllegalStateException("Cannot progress — the delinquent-register check for this candidate returned a match."))
                .when(delinquentRegisterService).enforceDelinquentCheckCompletion(application);

        assertThrows(IllegalStateException.class, () ->
                guard.requireTransitionPreconditions(application, PipelineStage.REFERENCE_CHECK, PipelineStage.OFFER_PREPARATION));

        verify(delinquentRegisterService).enforceDelinquentCheckCompletion(application);
    }

    @Test
    @DisplayName("Rejecting out of Reference Check is never blocked by the psychometric or delinquent gates either")
    void rejectingOutOfReferenceCheckNeverBlockedByEitherNewGate() {
        assertDoesNotThrow(() ->
                guard.requireTransitionPreconditions(application, PipelineStage.REFERENCE_CHECK, PipelineStage.REJECTED));

        verifyNoInteractions(psychometricAssessmentService, delinquentRegisterService);
    }

    @Test
    @DisplayName("A requisition with no DOTS requirement configured at all still enforces the reference-check gate — the two controls are independent, not coupled")
    void referenceCheckGateEnforcedIndependentlyOfDotsConfiguration() {
        doThrow(new IllegalStateException("Cannot progress — 0 of 2 required reference checks completed."))
                .when(referenceCheckService).enforceReferenceCheckCompletion(application);
        // backgroundCheckService is a plain mock with no stubbed requirement — it simply does
        // nothing, exactly as the real DotsAfricaService does for a posting with no required
        // check types configured.

        assertThrows(IllegalStateException.class, () ->
                guard.requireTransitionPreconditions(application, PipelineStage.REFERENCE_CHECK, PipelineStage.OFFER_PREPARATION));
    }

    @Test
    @DisplayName("Rejecting out of Reference Check is never blocked by outstanding reference checks — that is exactly why you'd reject")
    void rejectingOutOfReferenceCheckNeverBlocked() {
        assertDoesNotThrow(() ->
                guard.requireTransitionPreconditions(application, PipelineStage.REFERENCE_CHECK, PipelineStage.REJECTED));

        verifyNoInteractions(referenceCheckService);
    }
}
