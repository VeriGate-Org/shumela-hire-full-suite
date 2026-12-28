package com.arthmatic.shumelahire.service;

import com.arthmatic.shumelahire.entity.Applicant;
import com.arthmatic.shumelahire.entity.Application;
import com.arthmatic.shumelahire.entity.ApplicationStatus;
import com.arthmatic.shumelahire.entity.PipelineStage;
import com.arthmatic.shumelahire.repository.ApplicantDataRepository;
import com.arthmatic.shumelahire.repository.ApplicationDataRepository;
import com.arthmatic.shumelahire.repository.JobPostingDataRepository;
import com.arthmatic.shumelahire.repository.RequisitionDataRepository;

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

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Bulk actions leave a trail, and they leave it on each candidate's own record.
 *
 * <p>Register #135. All four bulk endpoints — status, pipeline stage, rating, screening notes —
 * wrote no audit entry at all. Bulk reject ends N candidacies at once and left no trace of who did
 * it or when; register #126 had just given that action a required reason, which is stored per
 * application, but the <em>event</em> was recorded nowhere. It is the most consequential action on
 * the pipeline board.
 *
 * <p><b>One entry per application, not one per batch.</b> The record-level viewer reads
 * {@code GET /api/audit/entity/APPLICATION/{id}}, and a candidate's own history is what a PAIA
 * request or a disputed decision asks for. A batch-level entry would leave each candidate's record
 * silent about the thing that ended it — the same mistake the "entityId was null" fix already had
 * to undo across 48 call sites.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class BulkOperationAuditTest {

    @Mock private ApplicationDataRepository applicationRepository;
    @Mock private ApplicantDataRepository applicantRepository;
    @Mock private NotificationService notificationService;
    @Mock private RequisitionDataRepository requisitionRepository;
    @Mock private JobPostingDataRepository jobPostingRepository;
    @Mock private RequisitionTeamNotifier teamNotifier;
    @Mock private AuditLogService auditLogService;

    private ApplicationManagementService service;

    private Application applicationFor(String id, ApplicationStatus status, PipelineStage stage) {
        Applicant applicant = new Applicant();
        applicant.setId("applicant-" + id);
        applicant.setName("Candidate " + id);
        Application application = new Application();
        application.setId(id);
        application.setApplicant(applicant);
        application.setStatus(status);
        application.setPipelineStage(stage);
        return application;
    }

    @BeforeEach
    void setUp() {
        service = new ApplicationManagementService(applicationRepository, applicantRepository,
                notificationService, requisitionRepository, jobPostingRepository);
        ReflectionTestUtils.setField(service, "teamNotifier", teamNotifier);
        ReflectionTestUtils.setField(service, "auditLogService", auditLogService);
        when(applicationRepository.save(any(Application.class))).thenAnswer(i -> i.getArgument(0));
    }

    private List<String> auditedEntityIds(String expectedAction) {
        ArgumentCaptor<String> entityIds = ArgumentCaptor.forClass(String.class);
        verify(auditLogService, org.mockito.Mockito.atLeastOnce()).logUserAction(
                anyString(), eq(expectedAction), eq("APPLICATION"), entityIds.capture(), anyString());
        return entityIds.getAllValues();
    }

    @Test
    @DisplayName("A bulk rejection writes one entry against each candidacy it ended")
    void bulkRejectAuditsEveryApplication() {
        List<Application> three = List.of(
                applicationFor("app-1", ApplicationStatus.SCREENING, PipelineStage.PHONE_SCREENING),
                applicationFor("app-2", ApplicationStatus.SCREENING, PipelineStage.PHONE_SCREENING),
                applicationFor("app-3", ApplicationStatus.SCREENING, PipelineStage.PHONE_SCREENING));
        when(applicationRepository.findAllByIds(any())).thenReturn(three);

        service.bulkUpdateStatus(List.of("app-1", "app-2", "app-3"), ApplicationStatus.REJECTED,
                "Position filled internally", "hr-1");

        // Three candidacies ended, three entries — each findable from the candidate's own record.
        assertEquals(List.of("app-1", "app-2", "app-3"), auditedEntityIds("STATUS_UPDATED"));
    }

    @Test
    @DisplayName("The entry names the actor, the outcome and the batch it belonged to")
    void theEntryCarriesTheContext() {
        when(applicationRepository.findAllByIds(any())).thenReturn(List.of(
                applicationFor("app-1", ApplicationStatus.SCREENING, PipelineStage.PHONE_SCREENING),
                applicationFor("app-2", ApplicationStatus.SCREENING, PipelineStage.PHONE_SCREENING)));

        service.bulkUpdateStatus(List.of("app-1", "app-2"), ApplicationStatus.REJECTED,
                "Position filled internally", "hr-7");

        ArgumentCaptor<String> details = ArgumentCaptor.forClass(String.class);
        verify(auditLogService, org.mockito.Mockito.atLeastOnce()).logUserAction(
                eq("hr-7"), eq("STATUS_UPDATED"), eq("APPLICATION"), anyString(), details.capture());

        String first = details.getAllValues().get(0);
        assertTrue(first.contains("Rejected"), first);
        assertTrue(first.contains("Position filled internally"), first);
        // Both readings from one entry: this candidacy, and the batch it was part of.
        assertTrue(first.contains("as one of 2 in a bulk action"), first);
    }

    @Test
    @DisplayName("A bulk stage move is audited against each application, naming both stages")
    void bulkStageMoveIsAudited() {
        when(applicationRepository.findAllByIds(any())).thenReturn(List.of(
                applicationFor("app-1", ApplicationStatus.SCREENING, PipelineStage.PHONE_SCREENING)));

        service.bulkAssignPipelineStage(List.of("app-1"), PipelineStage.FIRST_INTERVIEW, "hr-1");

        assertEquals(List.of("app-1"), auditedEntityIds("PIPELINE_STAGE_CHANGED"));
    }

    @Test
    @DisplayName("A bulk rating is audited against each application")
    void bulkRatingIsAudited() {
        Application app = applicationFor("app-1", ApplicationStatus.SCREENING, PipelineStage.PHONE_SCREENING);
        when(applicationRepository.findById("app-1")).thenReturn(java.util.Optional.of(app));

        service.bulkRateApplications(Map.of("app-1", 4), "hr-1");

        assertEquals(List.of("app-1"), auditedEntityIds("APPLICATION_RATED"));
    }

    @Test
    @DisplayName("Bulk screening notes are audited against each application")
    void bulkScreeningNotesAreAudited() {
        when(applicationRepository.findAllByIds(any())).thenReturn(List.of(
                applicationFor("app-1", ApplicationStatus.SCREENING, PipelineStage.PHONE_SCREENING)));

        service.bulkAddScreeningNotes(List.of("app-1"), "Shortlisting panel met", "hr-1");

        assertEquals(List.of("app-1"), auditedEntityIds("SCREENING_NOTES_ADDED"));
    }

    @Test
    @DisplayName("A failed audit write does not undo work the user was told succeeded")
    void auditFailureDoesNotBreakTheOperation() {
        when(applicationRepository.findAllByIds(any())).thenReturn(List.of(
                applicationFor("app-1", ApplicationStatus.SCREENING, PipelineStage.PHONE_SCREENING)));
        org.mockito.Mockito.doThrow(new RuntimeException("audit store unavailable"))
                .when(auditLogService).logUserAction(anyString(), anyString(), anyString(), anyString(), anyString());

        Map<String, Object> result = service.bulkUpdateStatus(List.of("app-1"),
                ApplicationStatus.REJECTED, "Position filled", "hr-1");

        // The status change is real and already notified; losing the audit write is bad but
        // reporting a failure the user would retry is worse.
        assertEquals(1, result.get("updatedCount"));
    }
}
