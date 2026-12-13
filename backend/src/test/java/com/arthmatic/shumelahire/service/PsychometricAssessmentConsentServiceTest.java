package com.arthmatic.shumelahire.service;

import com.arthmatic.shumelahire.entity.Applicant;
import com.arthmatic.shumelahire.entity.Application;
import com.arthmatic.shumelahire.entity.PsychometricAssessmentConsent;
import com.arthmatic.shumelahire.entity.PsychometricConsentStatus;
import com.arthmatic.shumelahire.repository.ApplicationDataRepository;
import com.arthmatic.shumelahire.repository.PsychometricAssessmentConsentDataRepository;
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
 * Scaffold-only: consent capture ahead of a psychometric assessment, with no provider
 * integration behind it. These cases pin that requesting consent snapshots the candidate's
 * current name/email, and that recording a decision sets both the boolean and the status
 * consistently — obtained and declined are mutually exclusive outcomes, not independent flags.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class PsychometricAssessmentConsentServiceTest {

    @Mock
    private PsychometricAssessmentConsentDataRepository consentRepository;

    @Mock
    private ApplicationDataRepository applicationRepository;

    @Mock
    private AuditLogService auditLogService;

    private PsychometricAssessmentConsentService service;

    @BeforeEach
    void setUp() {
        service = new PsychometricAssessmentConsentService();
        ReflectionTestUtils.setField(service, "consentRepository", consentRepository);
        ReflectionTestUtils.setField(service, "applicationRepository", applicationRepository);
        ReflectionTestUtils.setField(service, "auditLogService", auditLogService);

        when(consentRepository.save(any(PsychometricAssessmentConsent.class)))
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

    @Test
    @DisplayName("requesting consent snapshots the candidate's name and email and starts PENDING_CONSENT")
    void requestConsentSnapshotsCandidateDetail() {
        when(applicationRepository.findById("app-1"))
                .thenReturn(Optional.of(applicationWithApplicant("Thandi", "thandi@example.com")));

        PsychometricAssessmentConsent consent = service.requestConsent("app-1", "SHL Verify", "hr-1");

        assertEquals("thandi@example.com", consent.getCandidateEmail());
        assertEquals(PsychometricConsentStatus.PENDING_CONSENT, consent.getStatus());
        assertEquals("SHL Verify", consent.getAssessmentType());
        assertFalse(consent.getConsentObtained());
        verify(consentRepository).save(any(PsychometricAssessmentConsent.class));
        verify(auditLogService).saveLog(eq("hr-1"), eq("PSYCHOMETRIC_CONSENT_REQUESTED"), anyString(), any(), anyString());
    }

    @Test
    @DisplayName("recording consent obtained sets the boolean, the timestamp and the status together")
    void recordingObtainedConsentIsConsistent() {
        PsychometricAssessmentConsent consent = new PsychometricAssessmentConsent();
        consent.setId("consent-1");
        consent.setStatus(PsychometricConsentStatus.PENDING_CONSENT);
        when(consentRepository.findById("consent-1")).thenReturn(Optional.of(consent));

        PsychometricAssessmentConsent result = service.recordConsent("consent-1", true);

        assertTrue(result.getConsentObtained());
        assertEquals(PsychometricConsentStatus.CONSENT_OBTAINED, result.getStatus());
        assertNotNull(result.getConsentObtainedAt());
    }

    @Test
    @DisplayName("recording consent declined sets the boolean false and the status to declined, not obtained")
    void recordingDeclinedConsentIsConsistent() {
        PsychometricAssessmentConsent consent = new PsychometricAssessmentConsent();
        consent.setId("consent-2");
        consent.setStatus(PsychometricConsentStatus.PENDING_CONSENT);
        when(consentRepository.findById("consent-2")).thenReturn(Optional.of(consent));

        PsychometricAssessmentConsent result = service.recordConsent("consent-2", false);

        assertFalse(result.getConsentObtained());
        assertEquals(PsychometricConsentStatus.CONSENT_DECLINED, result.getStatus());
    }

    @Test
    @DisplayName("requesting consent for an application that does not exist fails rather than creating an orphan record")
    void refusesAnUnknownApplication() {
        when(applicationRepository.findById("ghost")).thenReturn(Optional.empty());

        assertThrows(RuntimeException.class, () -> service.requestConsent("ghost", "SHL Verify", "hr-1"));
        verify(consentRepository, never()).save(any());
    }
}
