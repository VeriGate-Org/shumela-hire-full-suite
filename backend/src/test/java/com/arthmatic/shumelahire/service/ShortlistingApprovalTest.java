package com.arthmatic.shumelahire.service;

import com.arthmatic.shumelahire.entity.Application;
import com.arthmatic.shumelahire.entity.ApplicationStatus;
import com.arthmatic.shumelahire.entity.ShortlistApprovalStatus;
import com.arthmatic.shumelahire.entity.ShortlistScore;
import com.arthmatic.shumelahire.entity.User;
import com.arthmatic.shumelahire.repository.ApplicationDataRepository;
import com.arthmatic.shumelahire.repository.JobPostingDataRepository;
import com.arthmatic.shumelahire.repository.ShortlistScoreDataRepository;
import com.arthmatic.shumelahire.repository.UserDataRepository;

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
 * A shortlist decision made by anyone other than the Hiring Manager (or an Admin standing in for
 * one) needs the Hiring Manager's own sign-off before {@link ApplicationLifecycleGuard} will let
 * the candidate into an interview stage — see the decision-time rule in
 * {@code overrideShortlistDecision}/{@code autoShortlist} and the separate
 * {@code recordHiringManagerApproval} action this test covers.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class ShortlistingApprovalTest {

    @Mock private ShortlistScoreDataRepository shortlistScoreRepository;
    @Mock private ApplicationDataRepository applicationRepository;
    @Mock private AuditLogService auditLogService;
    @Mock private ApplicationLifecycleGuard applicationLifecycleGuard;
    @Mock private UserDataRepository userRepository;
    @Mock private JobPostingDataRepository jobPostingRepository;

    private ShortlistingService service;

    @BeforeEach
    void setUp() {
        service = new ShortlistingService();
        ReflectionTestUtils.setField(service, "shortlistScoreRepository", shortlistScoreRepository);
        ReflectionTestUtils.setField(service, "applicationRepository", applicationRepository);
        ReflectionTestUtils.setField(service, "auditLogService", auditLogService);
        ReflectionTestUtils.setField(service, "applicationLifecycleGuard", applicationLifecycleGuard);
        ReflectionTestUtils.setField(service, "userRepository", userRepository);
        ReflectionTestUtils.setField(service, "jobPostingRepository", jobPostingRepository);
    }

    private ShortlistScore scoreFor(String scoreId, String applicationId) {
        ShortlistScore score = new ShortlistScore();
        score.setId(scoreId);
        Application applicationStub = new Application();
        applicationStub.setId(applicationId);
        score.setApplication(applicationStub);
        when(shortlistScoreRepository.findById(scoreId)).thenReturn(Optional.of(score));
        when(shortlistScoreRepository.save(any(ShortlistScore.class))).thenAnswer(inv -> inv.getArgument(0));
        return score;
    }

    private User userWithRole(String userId, User.Role role) {
        User user = new User();
        user.setId(userId);
        user.setRole(role);
        when(userRepository.findById(userId)).thenReturn(Optional.of(user));
        return user;
    }

    // ── overrideShortlistDecision: the decision-time rule ──────────────────────────────

    @Test
    @DisplayName("A Recruiter's shortlist lands pending approval, not approved outright")
    void recruiterOverrideIsPending() {
        ShortlistScore score = scoreFor("score-1", "app-1");
        userWithRole("recruiter-1", User.Role.RECRUITER);

        service.overrideShortlistDecision("score-1", true, "Good fit", "recruiter-1");

        assertEquals(ShortlistApprovalStatus.PENDING_APPROVAL, score.getApprovalStatus());
        assertNull(score.getApprovedBy());
        assertNull(score.getApprovedAt());
    }

    @Test
    @DisplayName("A Hiring Manager's own shortlist call self-approves immediately")
    void hiringManagerOverrideSelfApproves() {
        ShortlistScore score = scoreFor("score-1", "app-1");
        userWithRole("hm-1", User.Role.HIRING_MANAGER);

        service.overrideShortlistDecision("score-1", true, "I want to see this one", "hm-1");

        assertEquals(ShortlistApprovalStatus.APPROVED, score.getApprovalStatus());
        assertEquals("hm-1", score.getApprovedBy());
        assertNotNull(score.getApprovedAt());
    }

    @Test
    @DisplayName("An Admin's shortlist call also self-approves, same as a Hiring Manager")
    void adminOverrideSelfApproves() {
        ShortlistScore score = scoreFor("score-1", "app-1");
        userWithRole("admin-1", User.Role.ADMIN);

        service.overrideShortlistDecision("score-1", true, "Approved on review", "admin-1");

        assertEquals(ShortlistApprovalStatus.APPROVED, score.getApprovalStatus());
    }

    @Test
    @DisplayName("An unresolvable actor is treated the same as not a Hiring Manager — fails closed, not open")
    void unresolvableActorIsPending() {
        ShortlistScore score = scoreFor("score-1", "app-1");
        // No stub for userRepository.findById("ghost") — Optional.empty() by default.

        service.overrideShortlistDecision("score-1", true, "reason", "ghost");

        assertEquals(ShortlistApprovalStatus.PENDING_APPROVAL, score.getApprovalStatus());
    }

    @Test
    @DisplayName("Excluding a candidate clears any prior approval state rather than leaving a stale one")
    void excludingClearsApprovalState() {
        ShortlistScore score = scoreFor("score-1", "app-1");
        score.setApprovalStatus(ShortlistApprovalStatus.APPROVED);
        score.setApprovedBy("hm-1");
        userWithRole("recruiter-1", User.Role.RECRUITER);

        service.overrideShortlistDecision("score-1", false, "No longer a fit", "recruiter-1");

        assertNull(score.getApprovalStatus());
        assertNull(score.getApprovedBy());
    }

    // ── autoShortlist: the same rule, applied per batch run ──────────────────────────────

    @Test
    @DisplayName("Auto-shortlist run by a Recruiter lands every shortlisted row pending approval")
    void autoShortlistByRecruiterIsPending() {
        Application application = new Application();
        application.setId("app-1");
        // Not SUBMITTED: avoids the advance-to-SCREENING branch, which also emails the candidate —
        // out of scope for this test, which is only about the approval-rule side effect.
        application.setStatus(ApplicationStatus.SCREENING);
        ShortlistScore score = new ShortlistScore();
        score.setId("score-1");
        score.setTotalScore(80.0);
        score.setApplication(application);

        when(applicationRepository.findByJobPostingIdOrderBySubmittedAtDesc("job-1")).thenReturn(java.util.List.of());
        when(shortlistScoreRepository.findByJobPostingIdOrderByScore("job-1")).thenReturn(java.util.List.of(score));
        when(applicationRepository.findById("app-1")).thenReturn(Optional.of(application));
        when(shortlistScoreRepository.save(any(ShortlistScore.class))).thenAnswer(inv -> inv.getArgument(0));
        userWithRole("recruiter-1", User.Role.RECRUITER);

        service.autoShortlist("job-1", 60.0, "recruiter-1");

        assertEquals(ShortlistApprovalStatus.PENDING_APPROVAL, score.getApprovalStatus());
    }

    @Test
    @DisplayName("Auto-shortlist run by a Hiring Manager self-approves every row it shortlists")
    void autoShortlistByHiringManagerSelfApproves() {
        Application application = new Application();
        application.setId("app-1");
        // Not SUBMITTED: avoids the advance-to-SCREENING branch, which also emails the candidate —
        // out of scope for this test, which is only about the approval-rule side effect.
        application.setStatus(ApplicationStatus.SCREENING);
        ShortlistScore score = new ShortlistScore();
        score.setId("score-1");
        score.setTotalScore(80.0);
        score.setApplication(application);

        when(applicationRepository.findByJobPostingIdOrderBySubmittedAtDesc("job-1")).thenReturn(java.util.List.of());
        when(shortlistScoreRepository.findByJobPostingIdOrderByScore("job-1")).thenReturn(java.util.List.of(score));
        when(applicationRepository.findById("app-1")).thenReturn(Optional.of(application));
        when(shortlistScoreRepository.save(any(ShortlistScore.class))).thenAnswer(inv -> inv.getArgument(0));
        userWithRole("hm-1", User.Role.HIRING_MANAGER);

        service.autoShortlist("job-1", 60.0, "hm-1");

        assertEquals(ShortlistApprovalStatus.APPROVED, score.getApprovalStatus());
        assertEquals("hm-1", score.getApprovedBy());
    }

    // ── setShortlistedForApplication: the id-echo-back regression ──────────────────────

    @Test
    @DisplayName("Shortlisting an application with no prior score succeeds instead of failing with a null score id")
    void shortlistingAnUnscoredApplicationSucceeds() {
        Application application = new Application();
        application.setId("app-99");
        when(applicationRepository.findById("app-99")).thenReturn(Optional.of(application));
        when(shortlistScoreRepository.findByApplicationId("app-99")).thenReturn(Optional.empty());

        // Simulates the fixed DynamoShortlistScoreRepository.afterSave(): a brand-new score comes
        // back from save() carrying the id it was actually persisted under, not null. Without that
        // fix this stub would leave the saved score's id null, and the production code would go on
        // to call overrideShortlistDecision(null, ...) and fail with "Score not found: null".
        when(shortlistScoreRepository.save(any(ShortlistScore.class))).thenAnswer(inv -> {
            ShortlistScore saved = inv.getArgument(0);
            if (saved.getId() == null) {
                saved.setId("generated-id");
                when(shortlistScoreRepository.findById("generated-id")).thenReturn(Optional.of(saved));
            }
            return saved;
        });
        userWithRole("hm-1", User.Role.HIRING_MANAGER);

        ShortlistScore result = service.setShortlistedForApplication("app-99", true, "Good fit", "hm-1");

        assertEquals("generated-id", result.getId());
        assertEquals(ShortlistApprovalStatus.APPROVED, result.getApprovalStatus());
    }

    // ── recordHiringManagerApproval ──────────────────────────────────────────────────

    @Test
    @DisplayName("Approving sets APPROVED, who, and when — and does not touch isShortlisted")
    void approvingSetsApprovalFields() {
        ShortlistScore score = scoreFor("score-1", "app-1");
        score.setIsShortlisted(true);
        when(applicationRepository.findById("app-1")).thenReturn(Optional.of(new Application()));

        service.recordHiringManagerApproval("score-1", true, "Looks right to me", "hm-1");

        assertEquals(ShortlistApprovalStatus.APPROVED, score.getApprovalStatus());
        assertEquals("hm-1", score.getApprovedBy());
        assertNotNull(score.getApprovedAt());
        assertTrue(score.getIsShortlisted());
        verify(auditLogService).logUserAction(eq("hm-1"), eq("SHORTLIST_APPROVED"), eq("SHORTLIST_SCORE"), eq("score-1"), anyString());
    }

    @Test
    @DisplayName("Rejecting removes the candidate from the shortlist in the same action")
    void rejectingClearsShortlisted() {
        ShortlistScore score = scoreFor("score-1", "app-1");
        score.setIsShortlisted(true);
        when(applicationRepository.findById("app-1")).thenReturn(Optional.of(new Application()));

        service.recordHiringManagerApproval("score-1", false, "Not aligned with the brief", "hm-1");

        assertEquals(ShortlistApprovalStatus.REJECTED, score.getApprovalStatus());
        assertFalse(score.getIsShortlisted());
        verify(auditLogService).logUserAction(eq("hm-1"), eq("SHORTLIST_REJECTED"), eq("SHORTLIST_SCORE"), eq("score-1"), anyString());
    }

    @Test
    @DisplayName("Approval consults the lifecycle guard the same way an override does")
    void approvalConsultsGuard() {
        scoreFor("score-1", "app-1");
        Application fullApplication = new Application();
        fullApplication.setId("app-1");
        when(applicationRepository.findById("app-1")).thenReturn(Optional.of(fullApplication));

        service.recordHiringManagerApproval("score-1", true, "ok", "hm-1");

        verify(applicationLifecycleGuard).requireNotTerminal(fullApplication, "approve a shortlist");
    }

    @Test
    @DisplayName("A guard refusal blocks the approval outright")
    void guardRefusalBlocksApproval() {
        scoreFor("score-1", "app-1");
        when(applicationRepository.findById("app-1")).thenReturn(Optional.of(new Application()));
        doThrow(new IllegalStateException("terminal"))
                .when(applicationLifecycleGuard).requireNotTerminal(any(), anyString());

        assertThrows(IllegalStateException.class, () ->
                service.recordHiringManagerApproval("score-1", true, "ok", "hm-1"));

        verify(shortlistScoreRepository, never()).save(any(ShortlistScore.class));
    }
}
