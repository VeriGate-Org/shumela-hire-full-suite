package com.arthmatic.shumelahire.service;

import com.arthmatic.shumelahire.entity.Application;
import com.arthmatic.shumelahire.entity.ShortlistScore;
import com.arthmatic.shumelahire.repository.ApplicationDataRepository;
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
 * Register #58-adjacent gap: an application that was already rejected, withdrawn or hired could
 * still be shortlisted or un-shortlisted, with no check at all. {@code setShortlistedForApplication}
 * always delegates to {@code overrideShortlistDecision}, so the guard lives there once, covering
 * both entry points.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class ShortlistingServiceLifecycleGuardTest {

    @Mock private ShortlistScoreDataRepository shortlistScoreRepository;
    @Mock private ApplicationDataRepository applicationRepository;
    @Mock private AuditLogService auditLogService;
    @Mock private ApplicationLifecycleGuard applicationLifecycleGuard;
    @Mock private UserDataRepository userRepository;

    private ShortlistingService service;

    @BeforeEach
    void setUp() {
        service = new ShortlistingService();
        ReflectionTestUtils.setField(service, "shortlistScoreRepository", shortlistScoreRepository);
        ReflectionTestUtils.setField(service, "applicationRepository", applicationRepository);
        ReflectionTestUtils.setField(service, "auditLogService", auditLogService);
        ReflectionTestUtils.setField(service, "applicationLifecycleGuard", applicationLifecycleGuard);
        ReflectionTestUtils.setField(service, "userRepository", userRepository);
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

    @Test
    @DisplayName("Overriding re-fetches the full application (never trusting the score's own stub) and consults the guard")
    void overrideConsultsGuardWithRehydratedApplication() {
        scoreFor("score-1", "app-1");
        Application fullApplication = new Application();
        fullApplication.setId("app-1");
        when(applicationRepository.findById("app-1")).thenReturn(Optional.of(fullApplication));

        service.overrideShortlistDecision("score-1", true, "Strong candidate", "hr-1");

        verify(applicationLifecycleGuard).requireNotTerminal(fullApplication, "shortlist");
    }

    @Test
    @DisplayName("A guard refusal (application already terminal) blocks the override outright")
    void guardRefusalBlocksOverride() {
        scoreFor("score-1", "app-1");
        Application fullApplication = new Application();
        fullApplication.setId("app-1");
        when(applicationRepository.findById("app-1")).thenReturn(Optional.of(fullApplication));
        doThrow(new IllegalStateException("Cannot shortlist — this application has already reached a terminal stage."))
                .when(applicationLifecycleGuard)
                .requireNotTerminal(any(), anyString());

        assertThrows(IllegalStateException.class, () ->
                service.overrideShortlistDecision("score-1", true, "Strong candidate", "hr-1"));

        verify(shortlistScoreRepository, never()).save(any(ShortlistScore.class));
    }

    @Test
    @DisplayName("A score with no application link at all skips the guard rather than failing")
    void scoreWithNoApplicationLinkSkipsGuard() {
        ShortlistScore score = new ShortlistScore();
        score.setId("score-2");
        when(shortlistScoreRepository.findById("score-2")).thenReturn(Optional.of(score));
        when(shortlistScoreRepository.save(any(ShortlistScore.class))).thenAnswer(inv -> inv.getArgument(0));

        assertDoesNotThrow(() -> service.overrideShortlistDecision("score-2", true, "reason", "hr-1"));

        verifyNoInteractions(applicationLifecycleGuard);
    }

    /**
     * Register #126: removing a candidate from a shortlist has to say why.
     *
     * <p>`ShortlistButton` used to send the literal `'Removed from the shortlist'` on a bare click,
     * which lands in `overrideReason` — the same field the panel-override screen fills from a
     * required textarea, and the same field the audit trail reads back as a person's stated reason.
     * Checked on the service rather than only in the dialog, because the field's whole value is
     * that it records what somebody actually decided.
     */
    @Test
    @DisplayName("Removing from the shortlist without a reason is refused")
    void removalRequiresAReason() {
        IllegalArgumentException thrown = assertThrows(IllegalArgumentException.class, () ->
                service.setShortlistedForApplication("app-1", false, null, "hr-1"));

        assertTrue(thrown.getMessage().contains("reason is required"), thrown.getMessage());
        // Refused before anything is read or written.
        verify(shortlistScoreRepository, never()).save(any(ShortlistScore.class));
    }

    @Test
    @DisplayName("A whitespace reason does not count as a reason for removal")
    void blankRemovalReasonIsRefused() {
        assertThrows(IllegalArgumentException.class, () ->
                service.setShortlistedForApplication("app-1", false, "   ", "hr-1"));
    }

    @Test
    @DisplayName("Adding to the shortlist still needs no reason — it is the reversible direction")
    void inclusionNeedsNoReason() {
        ShortlistScore score = new ShortlistScore();
        score.setId("score-1");
        Application stub = new Application();
        stub.setId("app-1");
        score.setApplication(stub);
        when(shortlistScoreRepository.findByApplicationId("app-1")).thenReturn(Optional.of(score));
        when(shortlistScoreRepository.findById("score-1")).thenReturn(Optional.of(score));
        when(shortlistScoreRepository.save(any(ShortlistScore.class))).thenAnswer(inv -> inv.getArgument(0));
        when(applicationRepository.findById("app-1")).thenReturn(Optional.of(stub));

        assertDoesNotThrow(() ->
                service.setShortlistedForApplication("app-1", true, null, "hr-1"));
    }
}
