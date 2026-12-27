package com.arthmatic.shumelahire.service;

import com.arthmatic.shumelahire.entity.Applicant;
import com.arthmatic.shumelahire.entity.Application;
import com.arthmatic.shumelahire.entity.ApplicationStatus;
import com.arthmatic.shumelahire.entity.PipelineStage;
import com.arthmatic.shumelahire.repository.ApplicantDataRepository;
import com.arthmatic.shumelahire.repository.ApplicationDataRepository;
import com.arthmatic.shumelahire.repository.PipelineTransitionDataRepository;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Ending a candidacy has to say why — on both paths that can end one.
 *
 * <p>Register #126. {@code notes} is an optional request parameter, so every terminal transition
 * could be taken with no reason at all. The application record page did exactly that, beneath a
 * dialog telling the user the decision was final, and the bulk endpoint — which ends N candidacies
 * in one call — had a {@code reason} slot that no caller had ever filled.
 *
 * <p>The rule deliberately exempts {@code HIRED}. It is just as irreversible and still confirms in
 * the UI, but it has no reason field: requiring one would demand a value with nowhere to go and
 * would 400 the whole hiring flow to protect nothing. The parameterised test below is what keeps
 * that exemption honest — it derives the expectation from {@code requiresReason()} rather than
 * restating a list, so a new status cannot be added to one and forgotten in the other.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class TerminalReasonRequiredTest {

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
        service = new ApplicationService(
                applicationRepository, applicantRepository, auditLogService, notificationService);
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
        when(applicationRepository.findById("app-1")).thenReturn(Optional.of(app));
        when(applicationRepository.save(any(Application.class))).thenAnswer(inv -> inv.getArgument(0));
        return app;
    }

    @Test
    @DisplayName("Rejecting with no reason is refused, and nothing is saved")
    void rejectingWithoutAReasonIsRefused() {
        stored(ApplicationStatus.INTERVIEW_SCHEDULED, PipelineStage.PANEL_INTERVIEW);

        IllegalArgumentException thrown = assertThrows(IllegalArgumentException.class, () ->
                service.updateApplicationStatus("app-1", ApplicationStatus.REJECTED, null, "hr-1"));

        assertTrue(thrown.getMessage().contains("reason is required"), thrown.getMessage());
        // Refused before any write — a half-applied ending is worse than a refused one.
        verify(applicationRepository, never()).save(any(Application.class));
    }

    @Test
    @DisplayName("A whitespace reason is not a reason")
    void blankReasonIsRefused() {
        stored(ApplicationStatus.INTERVIEW_SCHEDULED, PipelineStage.PANEL_INTERVIEW);

        assertThrows(IllegalArgumentException.class, () ->
                service.updateApplicationStatus("app-1", ApplicationStatus.REJECTED, "   ", "hr-1"));
    }

    @Test
    @DisplayName("Rejecting with a reason succeeds and stores it")
    void rejectingWithAReasonStoresIt() {
        Application app = stored(ApplicationStatus.INTERVIEW_SCHEDULED, PipelineStage.PANEL_INTERVIEW);

        service.updateApplicationStatus(
                "app-1", ApplicationStatus.REJECTED, "Did not meet the minimum qualification", "hr-1");

        assertEquals("Did not meet the minimum qualification", app.getRejectionReason());
    }

    @Test
    @DisplayName("Marking someone hired needs no reason — it is final, but there is no field for one")
    void hiringNeedsNoReason() {
        stored(ApplicationStatus.OFFER_ACCEPTED, PipelineStage.OFFER_ACCEPTED);

        // If this ever starts throwing, the hire button 400s in every environment.
        assertDoesNotThrow(() ->
                service.updateApplicationStatus("app-1", ApplicationStatus.HIRED, null, "hr-1"));
    }

    @Test
    @DisplayName("A non-terminal move still needs no reason")
    void progressingNeedsNoReason() {
        stored(ApplicationStatus.SUBMITTED, PipelineStage.APPLICATION_RECEIVED);

        assertDoesNotThrow(() ->
                service.updateApplicationStatus("app-1", ApplicationStatus.SCREENING, null, "hr-1"));
    }

    /**
     * The guard and the enum cannot drift: the expectation is read off {@code requiresReason()}
     * itself, so adding a status to that method without a reason path — or the reverse — fails here
     * rather than in production.
     */
    @ParameterizedTest
    @EnumSource(ApplicationStatus.class)
    @DisplayName("requiresReason() and the guard agree for every status")
    void guardMatchesTheEnumForEveryStatus(ApplicationStatus status) {
        if (status.requiresReason()) {
            assertThrows(IllegalArgumentException.class,
                    () -> ApplicationService.requireReasonForEnding(status, null),
                    status + " requires a reason, so the guard must refuse a null one");
            assertDoesNotThrow(() -> ApplicationService.requireReasonForEnding(status, "because"));
        } else {
            assertDoesNotThrow(() -> ApplicationService.requireReasonForEnding(status, null),
                    status + " does not require a reason, so the guard must let a null one through");
        }
    }

    @Test
    @DisplayName("Only the three endings with a field to store one require a reason")
    void exactlyTheseStatusesRequireAReason() {
        // Pinned explicitly as well as derived above: this is the decision itself, and it should
        // take a deliberate edit here to change it.
        // Declaration order, which is what values() yields.
        assertEquals(
                java.util.List.of(
                        ApplicationStatus.OFFER_DECLINED,
                        ApplicationStatus.REJECTED,
                        ApplicationStatus.WITHDRAWN),
                java.util.Arrays.stream(ApplicationStatus.values())
                        .filter(ApplicationStatus::requiresReason)
                        .toList());
    }

    @Test
    @DisplayName("Every status that requires a reason is itself terminal")
    void reasonedStatusesAreAllEndings() {
        assertTrue(java.util.Arrays.stream(ApplicationStatus.values())
                .filter(ApplicationStatus::requiresReason)
                .allMatch(ApplicationStatus::isTerminal));
    }
}
