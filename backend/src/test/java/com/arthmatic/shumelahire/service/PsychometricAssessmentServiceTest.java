package com.arthmatic.shumelahire.service;

import com.arthmatic.shumelahire.entity.Application;
import com.arthmatic.shumelahire.entity.ConsentRequest;
import com.arthmatic.shumelahire.entity.ConsentRequestStatus;
import com.arthmatic.shumelahire.entity.JobPosting;
import com.arthmatic.shumelahire.entity.PipelineStage;
import com.arthmatic.shumelahire.entity.PsychometricAssessment;
import com.arthmatic.shumelahire.entity.PsychometricAssessmentStatus;
import com.arthmatic.shumelahire.entity.Requisition;
import com.arthmatic.shumelahire.repository.ApplicationDataRepository;
import com.arthmatic.shumelahire.repository.ConsentRequestDataRepository;
import com.arthmatic.shumelahire.repository.PsychometricAssessmentDataRepository;
import com.arthmatic.shumelahire.repository.RequisitionDataRepository;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Pins the one rule that actually matters here: {@code schedule} refuses until the linked
 * {@link ConsentRequest} is {@code SIGNED} — everything else is a plain staff-driven status move.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class PsychometricAssessmentServiceTest {

    @Mock
    private PsychometricAssessmentDataRepository assessmentRepository;

    @Mock
    private ApplicationDataRepository applicationRepository;

    @Mock
    private ConsentRequestDataRepository consentRequestRepository;

    @Mock
    private StorageService storageService;

    @Mock
    private AuditLogService auditLogService;

    @Mock
    private ApplicationLifecycleGuard applicationLifecycleGuard;

    @Mock
    private ApplicationJobPostingResolver jobPostingResolver;

    @Mock
    private RequisitionDataRepository requisitionRepository;

    private PsychometricAssessmentService service;

    @BeforeEach
    void setUp() {
        service = new PsychometricAssessmentService();
        ReflectionTestUtils.setField(service, "assessmentRepository", assessmentRepository);
        ReflectionTestUtils.setField(service, "applicationRepository", applicationRepository);
        ReflectionTestUtils.setField(service, "consentRequestRepository", consentRequestRepository);
        ReflectionTestUtils.setField(service, "storageService", storageService);
        ReflectionTestUtils.setField(service, "auditLogService", auditLogService);
        ReflectionTestUtils.setField(service, "applicationLifecycleGuard", applicationLifecycleGuard);
        ReflectionTestUtils.setField(service, "jobPostingResolver", jobPostingResolver);
        ReflectionTestUtils.setField(service, "requisitionRepository", requisitionRepository);

        when(assessmentRepository.save(any(PsychometricAssessment.class)))
                .thenAnswer(inv -> inv.getArgument(0));
    }

    private void requisitionRequires(Application application, boolean enforce) {
        JobPosting jobPosting = new JobPosting();
        jobPosting.setRequisitionId("req-1");
        when(jobPostingResolver.resolve(application)).thenReturn(Optional.of(jobPosting));

        Requisition requisition = new Requisition();
        requisition.setEnforcePsychometricCompletion(enforce);
        when(requisitionRepository.findById("req-1")).thenReturn(Optional.of(requisition));
    }

    private PsychometricAssessment assessmentFor(String id, String applicationId, String consentRequestId) {
        PsychometricAssessment assessment = new PsychometricAssessment();
        assessment.setId(id);
        Application application = new Application();
        application.setId(applicationId);
        assessment.setApplication(application);
        assessment.setConsentRequestId(consentRequestId);
        assessment.setStatus(PsychometricAssessmentStatus.PENDING_CONSENT);
        return assessment;
    }

    private ConsentRequest consentWithStatus(String id, ConsentRequestStatus status) {
        ConsentRequest consent = new ConsentRequest();
        consent.setId(id);
        consent.setStatus(status);
        return consent;
    }

    @Test
    @DisplayName("requesting an assessment for an unknown application fails rather than creating an orphan record")
    void requestRefusesUnknownApplication() {
        when(applicationRepository.findById("ghost")).thenReturn(Optional.empty());

        assertThrows(IllegalArgumentException.class, () -> service.request("ghost", null, "hr-1"));
        verify(assessmentRepository, never()).save(any());
    }

    @Test
    @DisplayName("requesting an assessment starts PENDING_CONSENT and records the requester")
    void requestSucceeds() {
        Application application = new Application();
        application.setId("app-1");
        when(applicationRepository.findById("app-1")).thenReturn(Optional.of(application));
        when(consentRequestRepository.findById("consent-1"))
                .thenReturn(Optional.of(consentWithStatus("consent-1", ConsentRequestStatus.PENDING_SEND)));

        PsychometricAssessment result = service.request("app-1", "consent-1", "hr-1");

        assertEquals(PsychometricAssessmentStatus.PENDING_CONSENT, result.getStatus());
        assertEquals("hr-1", result.getRequestedBy());
        assertEquals("consent-1", result.getConsentRequestId());
        verify(auditLogService).saveLog(eq("hr-1"), eq("PSYCHOMETRIC_ASSESSMENT_REQUESTED"), anyString(), any(), anyString());
    }

    @Test
    @DisplayName("scheduling is refused when there is no linked consent request at all")
    void scheduleRefusedWithoutConsentLink() {
        PsychometricAssessment assessment = assessmentFor("assess-1", "app-1", null);
        when(assessmentRepository.findById("assess-1")).thenReturn(Optional.of(assessment));

        assertThrows(IllegalStateException.class,
                () -> service.schedule("assess-1", LocalDateTime.now().plusDays(1), "hr-1"));
        verify(assessmentRepository, never()).save(any());
    }

    @Test
    @DisplayName("scheduling is refused when the linked consent request has not been signed yet")
    void scheduleRefusedWhenConsentNotSigned() {
        PsychometricAssessment assessment = assessmentFor("assess-1", "app-1", "consent-1");
        when(assessmentRepository.findById("assess-1")).thenReturn(Optional.of(assessment));
        when(consentRequestRepository.findById("consent-1"))
                .thenReturn(Optional.of(consentWithStatus("consent-1", ConsentRequestStatus.SENT)));

        assertThrows(IllegalStateException.class,
                () -> service.schedule("assess-1", LocalDateTime.now().plusDays(1), "hr-1"));
        verify(assessmentRepository, never()).save(any());
    }

    @Test
    @DisplayName("scheduling succeeds once the linked consent request is SIGNED")
    void scheduleSucceedsWhenConsentSigned() {
        PsychometricAssessment assessment = assessmentFor("assess-1", "app-1", "consent-1");
        when(assessmentRepository.findById("assess-1")).thenReturn(Optional.of(assessment));
        when(consentRequestRepository.findById("consent-1"))
                .thenReturn(Optional.of(consentWithStatus("consent-1", ConsentRequestStatus.SIGNED)));
        LocalDateTime when = LocalDateTime.now().plusDays(2);

        PsychometricAssessment result = service.schedule("assess-1", when, "hr-1");

        assertEquals(PsychometricAssessmentStatus.SCHEDULED, result.getStatus());
        assertEquals(when, result.getScheduledAt());
    }

    @Test
    @DisplayName("scheduling requires a date/time")
    void scheduleRequiresDateTime() {
        PsychometricAssessment assessment = assessmentFor("assess-1", "app-1", "consent-1");
        when(assessmentRepository.findById("assess-1")).thenReturn(Optional.of(assessment));

        assertThrows(IllegalArgumentException.class, () -> service.schedule("assess-1", null, "hr-1"));
    }

    @Test
    @DisplayName("starting is refused unless the assessment has been scheduled first")
    void startRefusedWhenNotScheduled() {
        PsychometricAssessment assessment = assessmentFor("assess-1", "app-1", "consent-1");
        when(assessmentRepository.findById("assess-1")).thenReturn(Optional.of(assessment));

        assertThrows(IllegalStateException.class, () -> service.start("assess-1", "hr-1"));
    }

    @Test
    @DisplayName("starting moves a scheduled assessment to IN_PROGRESS")
    void startSucceeds() {
        PsychometricAssessment assessment = assessmentFor("assess-1", "app-1", "consent-1");
        assessment.setStatus(PsychometricAssessmentStatus.SCHEDULED);
        when(assessmentRepository.findById("assess-1")).thenReturn(Optional.of(assessment));

        PsychometricAssessment result = service.start("assess-1", "hr-1");

        assertEquals(PsychometricAssessmentStatus.IN_PROGRESS, result.getStatus());
    }

    @Test
    @DisplayName("completing requires a non-empty report file")
    void completeRequiresFile() {
        PsychometricAssessment assessment = assessmentFor("assess-1", "app-1", "consent-1");
        when(assessmentRepository.findById("assess-1")).thenReturn(Optional.of(assessment));

        assertThrows(IllegalArgumentException.class,
                () -> service.complete("assess-1", null, "Strong fit", null, "hr-1"));
    }

    @Test
    @DisplayName("completing requires a non-blank recommendation")
    void completeRequiresRecommendation() throws Exception {
        PsychometricAssessment assessment = assessmentFor("assess-1", "app-1", "consent-1");
        when(assessmentRepository.findById("assess-1")).thenReturn(Optional.of(assessment));
        MockMultipartFile file = new MockMultipartFile("file", "report.pdf", "application/pdf", new byte[]{1, 2, 3});

        assertThrows(IllegalArgumentException.class,
                () -> service.complete("assess-1", file, "  ", null, "hr-1"));
        verifyNoInteractions(storageService);
    }

    @Test
    @DisplayName("completing stores the report, records the recommendation, and marks COMPLETED")
    void completeSucceeds() throws Exception {
        PsychometricAssessment assessment = assessmentFor("assess-1", "app-1", "consent-1");
        when(assessmentRepository.findById("assess-1")).thenReturn(Optional.of(assessment));
        MockMultipartFile file = new MockMultipartFile("file", "report.pdf", "application/pdf", new byte[]{1, 2, 3});
        when(storageService.store(eq(file), anyString())).thenReturn("psychometric-reports/app-1/report.pdf");

        PsychometricAssessment result = service.complete("assess-1", file, "Strong fit for the role", null, "hr-1");

        assertEquals(PsychometricAssessmentStatus.COMPLETED, result.getStatus());
        assertEquals("Strong fit for the role", result.getRecommendation());
        assertEquals("psychometric-reports/app-1/report.pdf", result.getReportDocumentKey());
        assertEquals("report.pdf", result.getReportDocumentFilename());
        assertEquals("hr-1", result.getCompletedBy());
        assertNotNull(result.getCompletedAt());
        assertNull(result.getScore());
    }

    @Test
    @DisplayName("completing with a score records it")
    void completeRecordsScore() throws Exception {
        PsychometricAssessment assessment = assessmentFor("assess-1", "app-1", "consent-1");
        when(assessmentRepository.findById("assess-1")).thenReturn(Optional.of(assessment));
        MockMultipartFile file = new MockMultipartFile("file", "report.pdf", "application/pdf", new byte[]{1, 2, 3});
        when(storageService.store(eq(file), anyString())).thenReturn("psychometric-reports/app-1/report.pdf");

        PsychometricAssessment result = service.complete("assess-1", file, "Strong fit for the role", 4, "hr-1");

        assertEquals(4, result.getScore());
    }

    @Test
    @DisplayName("completing refuses a score outside 1-5")
    void completeRefusesOutOfRangeScore() throws Exception {
        PsychometricAssessment assessment = assessmentFor("assess-1", "app-1", "consent-1");
        when(assessmentRepository.findById("assess-1")).thenReturn(Optional.of(assessment));
        MockMultipartFile file = new MockMultipartFile("file", "report.pdf", "application/pdf", new byte[]{1, 2, 3});

        assertThrows(IllegalArgumentException.class,
                () -> service.complete("assess-1", file, "Strong fit", 6, "hr-1"));
        verifyNoInteractions(storageService);
    }

    @Test
    @DisplayName("completing an already-completed assessment is refused")
    void completeRefusedWhenAlreadyTerminal() {
        PsychometricAssessment assessment = assessmentFor("assess-1", "app-1", "consent-1");
        assessment.setStatus(PsychometricAssessmentStatus.COMPLETED);
        when(assessmentRepository.findById("assess-1")).thenReturn(Optional.of(assessment));
        MockMultipartFile file = new MockMultipartFile("file", "report.pdf", "application/pdf", new byte[]{1});

        assertThrows(IllegalStateException.class,
                () -> service.complete("assess-1", file, "Strong fit", null, "hr-1"));
    }

    @Test
    @DisplayName("cancelling moves a non-terminal assessment to CANCELLED")
    void cancelSucceeds() {
        PsychometricAssessment assessment = assessmentFor("assess-1", "app-1", "consent-1");
        when(assessmentRepository.findById("assess-1")).thenReturn(Optional.of(assessment));

        PsychometricAssessment result = service.cancel("assess-1", "Candidate withdrew", "hr-1");

        assertEquals(PsychometricAssessmentStatus.CANCELLED, result.getStatus());
    }

    @Test
    @DisplayName("cancelling an already-terminal assessment is refused")
    void cancelRefusedWhenAlreadyTerminal() {
        PsychometricAssessment assessment = assessmentFor("assess-1", "app-1", "consent-1");
        assessment.setStatus(PsychometricAssessmentStatus.CANCELLED);
        when(assessmentRepository.findById("assess-1")).thenReturn(Optional.of(assessment));

        assertThrows(IllegalStateException.class, () -> service.cancel("assess-1", "Already done", "hr-1"));
    }

    @Test
    @DisplayName("fetching assessments for an application delegates straight to the repository")
    void getForApplicationDelegates() {
        service.getForApplication("app-1");

        verify(assessmentRepository).findByApplicationIdOrderByCreatedAtDesc("app-1");
    }

    @Test
    @DisplayName("latestCompletedScoredAssessment finds a completed assessment with a score, ignoring an earlier scheduled one")
    void latestCompletedScoredAssessmentFindsRealResult() {
        PsychometricAssessment scheduled = assessmentFor("assess-1", "app-1", "consent-1");
        scheduled.setStatus(PsychometricAssessmentStatus.SCHEDULED);
        PsychometricAssessment completed = assessmentFor("assess-2", "app-1", "consent-1");
        completed.setStatus(PsychometricAssessmentStatus.COMPLETED);
        completed.setScore(4);
        when(assessmentRepository.findByApplicationIdOrderByCreatedAtDesc("app-1"))
                .thenReturn(List.of(scheduled, completed));

        Optional<PsychometricAssessment> result = service.latestCompletedScoredAssessment("app-1");

        assertTrue(result.isPresent());
        assertEquals("assess-2", result.get().getId());
    }

    @Test
    @DisplayName("latestCompletedScoredAssessment is empty for a completed assessment with no score")
    void latestCompletedScoredAssessmentIgnoresUnscoredCompletion() {
        PsychometricAssessment completedNoScore = assessmentFor("assess-1", "app-1", "consent-1");
        completedNoScore.setStatus(PsychometricAssessmentStatus.COMPLETED);
        when(assessmentRepository.findByApplicationIdOrderByCreatedAtDesc("app-1"))
                .thenReturn(List.of(completedNoScore));

        assertTrue(service.latestCompletedScoredAssessment("app-1").isEmpty());
    }

    @Test
    @DisplayName("Requesting consults the lifecycle guard with the First-Interview-to-Background-Check range")
    void requestConsultsLifecycleGuard() {
        Application application = new Application();
        application.setId("app-1");
        when(applicationRepository.findById("app-1")).thenReturn(Optional.of(application));

        service.request("app-1", null, "hr-1");

        verify(applicationLifecycleGuard).requireStageWithin(
                eq(application), eq(PipelineStage.FIRST_INTERVIEW), eq(PipelineStage.BACKGROUND_CHECK),
                eq("request a psychometric assessment"));
    }

    @Test
    @DisplayName("A lifecycle-guard refusal blocks the request outright")
    void requestRefusedByLifecycleGuard() {
        Application application = new Application();
        application.setId("app-1");
        when(applicationRepository.findById("app-1")).thenReturn(Optional.of(application));
        doThrow(new IllegalStateException("Cannot request a psychometric assessment at this stage."))
                .when(applicationLifecycleGuard)
                .requireStageWithin(any(), any(), any(), anyString());

        assertThrows(IllegalStateException.class, () -> service.request("app-1", null, "hr-1"));

        verify(assessmentRepository, never()).save(any(PsychometricAssessment.class));
    }

    @Test
    @DisplayName("Pipeline gate: passes when the requisition does not require a psychometric assessment at all")
    void enforcePsychometricCompletion_passesWhenNotRequired() {
        Application application = new Application();
        application.setId("app-1");
        when(jobPostingResolver.resolve(application)).thenReturn(Optional.empty());

        assertDoesNotThrow(() -> service.enforcePsychometricCompletion(application));
        verify(assessmentRepository, never()).findByApplicationIdOrderByCreatedAtDesc(anyString());
    }

    @Test
    @DisplayName("Pipeline gate: throws when required and no COMPLETED assessment is on file")
    void enforcePsychometricCompletion_throwsWhenRequiredAndNoneCompleted() {
        Application application = new Application();
        application.setId("app-1");
        requisitionRequires(application, true);
        PsychometricAssessment scheduled = assessmentFor("assess-1", "app-1", "consent-1");
        scheduled.setStatus(PsychometricAssessmentStatus.SCHEDULED);
        when(assessmentRepository.findByApplicationIdOrderByCreatedAtDesc("app-1"))
                .thenReturn(List.of(scheduled));

        IllegalStateException ex = assertThrows(IllegalStateException.class,
                () -> service.enforcePsychometricCompletion(application));
        assertTrue(ex.getMessage().contains("completed psychometric assessment"));
    }

    @Test
    @DisplayName("Pipeline gate: a COMPLETED assessment satisfies the gate regardless of its recommendation text")
    void enforcePsychometricCompletion_passesWhenCompletedOnFile() {
        Application application = new Application();
        application.setId("app-1");
        requisitionRequires(application, true);
        PsychometricAssessment completed = assessmentFor("assess-1", "app-1", "consent-1");
        completed.setStatus(PsychometricAssessmentStatus.COMPLETED);
        completed.setRecommendation("Not a good fit");
        when(assessmentRepository.findByApplicationIdOrderByCreatedAtDesc("app-1"))
                .thenReturn(List.of(completed));

        assertDoesNotThrow(() -> service.enforcePsychometricCompletion(application));
    }

    @Test
    @DisplayName("summaryFor reports required/completed per application, batched")
    void summaryFor_reflectsRequiredAndCompleted() {
        Application application = new Application();
        application.setId("app-1");
        when(applicationRepository.findById("app-1")).thenReturn(Optional.of(application));
        requisitionRequires(application, true);
        PsychometricAssessment completed = assessmentFor("assess-1", "app-1", "consent-1");
        completed.setStatus(PsychometricAssessmentStatus.COMPLETED);
        when(assessmentRepository.findByApplicationIdOrderByCreatedAtDesc("app-1"))
                .thenReturn(List.of(completed));

        Map<String, PsychometricAssessmentService.PsychometricSummary> summaries =
                service.summaryFor(List.of("app-1"));

        PsychometricAssessmentService.PsychometricSummary summary = summaries.get("app-1");
        assertTrue(summary.required());
        assertTrue(summary.completed());
    }
}
