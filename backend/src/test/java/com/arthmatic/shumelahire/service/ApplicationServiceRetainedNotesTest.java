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
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

/**
 * A status update that says nothing must not erase what was already recorded.
 *
 * <p>Register #126. {@code notes} is {@code @RequestParam(required = false)} and the application
 * record page sent none at all, yet every arm of the status switch wrote it straight onto a field.
 * An absent note therefore overwrote stored text with {@code null}. The bulk path
 * ({@code ApplicationManagementService}) had guarded on non-blank since it was written; this
 * single-application path never did.
 *
 * <p>The investigation that opened this register named {@code REJECTED} as the victim, which turned
 * out to be the <em>least</em> reachable of the three: reaching {@code REJECTED} requires a
 * non-terminal source status, and almost nothing writes {@code rejectionReason} before that point,
 * so in practice it wrote null over null. The two cases below are the ones that actually destroyed
 * user-authored content, and neither was noticed when the register was scoped:
 *
 * <ul>
 *   <li>{@code rateApplication} stores a panel write-up in {@code interviewFeedback} — and guards on
 *       null while doing it, the correct pattern sitting in this very same class. Marking the
 *       interview complete afterwards with no notes wiped that write-up.</li>
 *   <li>{@code offerDetails} is written when the offer is prepared and extended, then overwritten
 *       when the candidate accepts — so accepting an offer erased its own terms.</li>
 * </ul>
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class ApplicationServiceRetainedNotesTest {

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
    @DisplayName("Marking an interview complete without notes keeps the panel's rated write-up")
    void completingAnInterviewKeepsExistingFeedback() {
        Application app = stored(ApplicationStatus.INTERVIEW_SCHEDULED, PipelineStage.PANEL_INTERVIEW);
        // What rateApplication(id, 4, "...") would have left behind.
        app.setInterviewFeedback("Strong on governance; follow up on SQL depth.");

        service.updateApplicationStatus("app-1", ApplicationStatus.INTERVIEW_COMPLETED, null, "hr-1");

        assertEquals("Strong on governance; follow up on SQL depth.", app.getInterviewFeedback(),
                "a status change carrying no notes is the caller saying nothing, not the caller "
                        + "asking for the panel's write-up to be deleted");
    }

    @Test
    @DisplayName("Accepting an offer without notes keeps the offer terms it was accepted on")
    void acceptingAnOfferKeepsItsTerms() {
        Application app = stored(ApplicationStatus.OFFERED, PipelineStage.OFFER_EXTENDED);
        app.setOfferDetails("R850k TCTC, start 1 Feb, 3-month probation");

        service.updateApplicationStatus("app-1", ApplicationStatus.OFFER_ACCEPTED, null, "hr-1");

        assertEquals("R850k TCTC, start 1 Feb, 3-month probation", app.getOfferDetails(),
                "the acceptance overwrote the very terms being accepted");
    }

    @Test
    @DisplayName("A blank note is treated as absent, not as a request to clear the field")
    void blankIsAbsentNotAnInstructionToClear() {
        Application app = stored(ApplicationStatus.INTERVIEW_SCHEDULED, PipelineStage.PANEL_INTERVIEW);
        app.setInterviewFeedback("Panel agreed to progress.");

        service.updateApplicationStatus("app-1", ApplicationStatus.INTERVIEW_COMPLETED, "   ", "hr-1");

        assertEquals("Panel agreed to progress.", app.getInterviewFeedback());
    }

    @Test
    @DisplayName("A note that is actually supplied still replaces what was there")
    void suppliedNotesStillWin() {
        Application app = stored(ApplicationStatus.INTERVIEW_SCHEDULED, PipelineStage.PANEL_INTERVIEW);
        app.setInterviewFeedback("Interim note.");

        service.updateApplicationStatus(
                "app-1", ApplicationStatus.INTERVIEW_COMPLETED, "Final panel write-up.", "hr-1");

        // The guard must not turn into "first write wins" — that would be the opposite bug.
        assertEquals("Final panel write-up.", app.getInterviewFeedback());
    }

    @Test
    @DisplayName("A withdrawal records both its reason and its timestamp")
    void withdrawalRecordsReasonAndTimestamp() {
        Application app = stored(ApplicationStatus.SCREENING, PipelineStage.PHONE_SCREENING);

        service.updateApplicationStatus(
                "app-1", ApplicationStatus.WITHDRAWN, "Accepted another offer", "hr-1");

        assertEquals("Accepted another offer", app.getWithdrawalReason());
        // The timestamp is unconditional in the switch — only the reason reads through retaining() —
        // so this pins that guarding the reason did not accidentally make the stamp conditional too.
        org.junit.jupiter.api.Assertions.assertNotNull(app.getWithdrawnAt());
    }
}
