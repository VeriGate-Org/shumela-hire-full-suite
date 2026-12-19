package com.arthmatic.shumelahire.service;

import com.arthmatic.shumelahire.entity.Applicant;
import com.arthmatic.shumelahire.entity.Application;
import com.arthmatic.shumelahire.entity.ConsentRequest;
import com.arthmatic.shumelahire.entity.ConsentRequestStatus;
import com.arthmatic.shumelahire.entity.ConsentType;
import com.arthmatic.shumelahire.entity.PipelineStage;
import com.arthmatic.shumelahire.repository.ApplicationDataRepository;
import com.arthmatic.shumelahire.repository.ConsentRequestDataRepository;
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
 * Pins the two mutually exclusive paths a {@link ConsentRequest} can take after creation: sent
 * for e-signature via the existing {@link ESignatureService}, or flagged for manual/wet-signature
 * handling — never both at once.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class ConsentRequestServiceTest {

    @Mock
    private ConsentRequestDataRepository consentRequestRepository;

    @Mock
    private ApplicationDataRepository applicationRepository;

    @Mock
    private ESignatureService eSignatureService;

    @Mock
    private NotificationService notificationService;

    @Mock
    private AuditLogService auditLogService;

    @Mock
    private ApplicationLifecycleGuard applicationLifecycleGuard;

    private ConsentRequestService service;

    @BeforeEach
    void setUp() {
        service = new ConsentRequestService();
        ReflectionTestUtils.setField(service, "consentRequestRepository", consentRequestRepository);
        ReflectionTestUtils.setField(service, "applicationRepository", applicationRepository);
        ReflectionTestUtils.setField(service, "eSignatureService", eSignatureService);
        ReflectionTestUtils.setField(service, "notificationService", notificationService);
        ReflectionTestUtils.setField(service, "auditLogService", auditLogService);
        ReflectionTestUtils.setField(service, "applicationLifecycleGuard", applicationLifecycleGuard);

        when(consentRequestRepository.save(any(ConsentRequest.class)))
                .thenAnswer(inv -> inv.getArgument(0));
    }

    private Application applicationWithApplicant(String name, String email) {
        Application application = new Application();
        application.setId("app-1");
        Applicant applicant = new Applicant();
        applicant.setName(name);
        applicant.setSurname("Candidate");
        applicant.setEmail(email);
        application.setApplicant(applicant);
        return application;
    }

    private ConsentRequest consentFor(String id, String applicationId) {
        ConsentRequest consent = new ConsentRequest();
        consent.setId(id);
        Application application = new Application();
        application.setId(applicationId);
        consent.setApplication(application);
        consent.setConsentType(ConsentType.DOTS_BACKGROUND_CHECK);
        consent.setStatus(ConsentRequestStatus.PENDING_SEND);
        return consent;
    }

    @Test
    @DisplayName("requesting consent snapshots the candidate's name and email and starts PENDING_SEND")
    void requestConsentSnapshotsCandidateDetail() {
        when(applicationRepository.findById("app-1"))
                .thenReturn(Optional.of(applicationWithApplicant("Thandi", "thandi@example.com")));

        ConsentRequest consent = service.requestConsent("app-1", ConsentType.IDC_RECRUITMENT, null, "hr-1");

        assertEquals("thandi@example.com", consent.getCandidateEmail());
        assertEquals(ConsentRequestStatus.PENDING_SEND, consent.getStatus());
        assertEquals(ConsentType.IDC_RECRUITMENT, consent.getConsentType());
        assertFalse(Boolean.TRUE.equals(consent.getHandledManually()));
        verify(consentRequestRepository).save(any(ConsentRequest.class));
        verify(auditLogService).saveLog(eq("hr-1"), eq("CONSENT_REQUESTED"), anyString(), any(), anyString());
    }

    @Test
    @DisplayName("requesting consent for an application that does not exist fails rather than creating an orphan record")
    void refusesAnUnknownApplication() {
        when(applicationRepository.findById("ghost")).thenReturn(Optional.empty());

        assertThrows(RuntimeException.class,
                () -> service.requestConsent("ghost", ConsentType.IDC_RECRUITMENT, null, "hr-1"));
        verify(consentRequestRepository, never()).save(any());
    }

    @Test
    @DisplayName("flagging for manual handling requires a non-blank reason")
    void flagForManualHandlingRequiresReason() {
        ConsentRequest consent = consentFor("consent-1", "app-1");
        when(consentRequestRepository.findById("consent-1")).thenReturn(Optional.of(consent));

        assertThrows(IllegalArgumentException.class,
                () -> service.flagForManualHandling("consent-1", "  ", "hr-1"));
        verify(consentRequestRepository, never()).save(any());
    }

    @Test
    @DisplayName("flagging for manual handling sets the flag, reason and AWAITING_MANUAL status")
    void flagForManualHandlingSucceeds() {
        ConsentRequest consent = consentFor("consent-1", "app-1");
        when(consentRequestRepository.findById("consent-1")).thenReturn(Optional.of(consent));

        ConsentRequest result = service.flagForManualHandling("consent-1", "UKZN requires wet signature", "hr-1");

        assertTrue(result.getHandledManually());
        assertEquals("UKZN requires wet signature", result.getManualHandlingReason());
        assertEquals(ConsentRequestStatus.AWAITING_MANUAL, result.getStatus());
    }

    @Test
    @DisplayName("flagging for manual handling is refused once an e-signature envelope already exists")
    void flagForManualHandlingRefusedAfterEnvelopeSent() {
        ConsentRequest consent = consentFor("consent-1", "app-1");
        consent.setESignatureEnvelopeId("SIM-123");
        when(consentRequestRepository.findById("consent-1")).thenReturn(Optional.of(consent));

        assertThrows(IllegalStateException.class,
                () -> service.flagForManualHandling("consent-1", "UKZN requires wet signature", "hr-1"));
        verify(consentRequestRepository, never()).save(any());
    }

    @Test
    @DisplayName("sending for signature is refused when the request is flagged for manual handling")
    void sendForSignatureRefusedWhenHandledManually() {
        ConsentRequest consent = consentFor("consent-1", "app-1");
        consent.setHandledManually(true);
        when(consentRequestRepository.findById("consent-1")).thenReturn(Optional.of(consent));

        assertThrows(IllegalStateException.class,
                () -> service.sendForSignature("consent-1", "thandi@example.com", "Thandi Candidate", "hr-1"));
        verifyNoInteractions(eSignatureService);
    }

    @Test
    @DisplayName("sending for signature persists the envelope id, provider status and SENT status")
    void sendForSignaturePersistsEnvelopeFields() {
        ConsentRequest consent = consentFor("consent-1", "app-1");
        when(consentRequestRepository.findById("consent-1")).thenReturn(Optional.of(consent));
        when(applicationRepository.findById("app-1"))
                .thenReturn(Optional.of(applicationWithApplicant("Thandi", "thandi@example.com")));
        when(eSignatureService.sendDocumentForSignature(anyString(), any(byte[].class), anyString(),
                anyString(), anyString(), eq("CONSENT_REQUEST"), eq("consent-1")))
                .thenReturn("SIM-abc-123");

        ConsentRequest result = service.sendForSignature(
                "consent-1", "thandi@example.com", "Thandi Candidate", "hr-1");

        assertEquals("SIM-abc-123", result.getESignatureEnvelopeId());
        assertEquals("sent", result.getESignatureStatus());
        assertEquals("thandi@example.com", result.getESignatureSignerEmail());
        assertEquals(ConsentRequestStatus.SENT, result.getStatus());
        assertNotNull(result.getESignatureSentAt());
        verify(notificationService).notifyConsentFormSent(any(ConsentRequest.class), any(Application.class));
    }

    @Test
    @DisplayName("recording manual completion is refused when the request was never flagged for manual handling")
    void recordManualCompletionRefusedWhenNotFlagged() {
        ConsentRequest consent = consentFor("consent-1", "app-1");
        when(consentRequestRepository.findById("consent-1")).thenReturn(Optional.of(consent));

        assertThrows(IllegalStateException.class,
                () -> service.recordManualCompletion("consent-1", "hr-1", "Signed on paper"));
    }

    @Test
    @DisplayName("recording manual completion sets MANUALLY_COMPLETED with timestamp and note")
    void recordManualCompletionSucceeds() {
        ConsentRequest consent = consentFor("consent-1", "app-1");
        consent.setHandledManually(true);
        consent.setStatus(ConsentRequestStatus.AWAITING_MANUAL);
        when(consentRequestRepository.findById("consent-1")).thenReturn(Optional.of(consent));

        ConsentRequest result = service.recordManualCompletion("consent-1", "hr-1", "Signed on paper");

        assertEquals(ConsentRequestStatus.MANUALLY_COMPLETED, result.getStatus());
        assertEquals("hr-1", result.getManuallyCompletedBy());
        assertEquals("Signed on paper", result.getManualCompletionNote());
        assertNotNull(result.getManuallyCompletedAt());
    }

    @Test
    @DisplayName("Requesting IDC recruitment consent only requires a non-terminal application, not a specific stage window")
    void idcRecruitmentConsentRequiresOnlyNonTerminal() {
        Application application = applicationWithApplicant("Thandi", "thandi@example.com");
        when(applicationRepository.findById("app-1")).thenReturn(Optional.of(application));

        service.requestConsent("app-1", ConsentType.IDC_RECRUITMENT, null, "hr-1");

        verify(applicationLifecycleGuard).requireNotTerminal(application, "request a consent form");
        verify(applicationLifecycleGuard, never()).requireStageWithin(any(), any(), any(), anyString());
    }

    @Test
    @DisplayName("Requesting a background-check or psychometric consent is scoped to the Final-Interview-to-Background-Check window")
    void backgroundCheckConsentRequiresStageWindow() {
        Application application = applicationWithApplicant("Thandi", "thandi@example.com");
        when(applicationRepository.findById("app-1")).thenReturn(Optional.of(application));

        service.requestConsent("app-1", ConsentType.DOTS_BACKGROUND_CHECK, null, "hr-1");

        verify(applicationLifecycleGuard).requireStageWithin(
                application, PipelineStage.FINAL_INTERVIEW, PipelineStage.BACKGROUND_CHECK, "request a consent form");
        verify(applicationLifecycleGuard, never()).requireNotTerminal(any(), anyString());
    }

    @Test
    @DisplayName("A lifecycle-guard refusal blocks the consent request outright")
    void guardRefusalBlocksConsentRequest() {
        Application application = applicationWithApplicant("Thandi", "thandi@example.com");
        when(applicationRepository.findById("app-1")).thenReturn(Optional.of(application));
        doThrow(new IllegalStateException("Cannot request a consent form at this stage."))
                .when(applicationLifecycleGuard)
                .requireStageWithin(any(), any(), any(), anyString());

        assertThrows(IllegalStateException.class, () ->
                service.requestConsent("app-1", ConsentType.PSYCHOMETRIC_ASSESSMENT, null, "hr-1"));

        verify(consentRequestRepository, never()).save(any(ConsentRequest.class));
    }
}
