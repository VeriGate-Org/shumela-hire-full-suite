package com.arthmatic.shumelahire.service;

import com.arthmatic.shumelahire.entity.Applicant;
import com.arthmatic.shumelahire.entity.Application;
import com.arthmatic.shumelahire.entity.JobPosting;
import com.arthmatic.shumelahire.entity.NotificationPriority;
import com.arthmatic.shumelahire.entity.NotificationType;
import com.arthmatic.shumelahire.entity.ReferenceCheck;
import com.arthmatic.shumelahire.entity.ReferenceCheckCompletionMethod;
import com.arthmatic.shumelahire.entity.ReferenceCheckStatus;
import com.arthmatic.shumelahire.entity.ReferenceCheckTemplate;
import com.arthmatic.shumelahire.entity.Requisition;
import com.arthmatic.shumelahire.entity.Tenant;
import com.arthmatic.shumelahire.repository.ApplicantDataRepository;
import com.arthmatic.shumelahire.repository.ApplicationDataRepository;
import com.arthmatic.shumelahire.repository.EmailTemplateDataRepository;
import com.arthmatic.shumelahire.repository.ReferenceCheckDataRepository;
import com.arthmatic.shumelahire.repository.ReferenceCheckTemplateDataRepository;
import com.arthmatic.shumelahire.repository.RequisitionDataRepository;
import com.arthmatic.shumelahire.repository.TenantDataRepository;
import com.arthmatic.shumelahire.service.email.EmailTemplateRenderer;
import com.arthmatic.shumelahire.service.integration.EmailService;

import com.arthmatic.shumelahire.config.tenant.TenantContext;
import org.junit.jupiter.api.AfterEach;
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

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Pins the one shared completion path behind both ways a {@link ReferenceCheck} can be filled in
 * — the referee's self-service link and a staff member's phone-fallback entry — and the
 * independent pipeline-gate enforcement (register #82) that does not rely on DOTS Africa at all.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class ReferenceCheckServiceTest {

    @Mock private ReferenceCheckDataRepository referenceCheckRepository;
    @Mock private ReferenceCheckTemplateDataRepository referenceCheckTemplateRepository;
    @Mock private ApplicationDataRepository applicationRepository;
    @Mock private ApplicantDataRepository applicantRepository;
    @Mock private ApplicationJobPostingResolver jobPostingResolver;
    @Mock private RequisitionDataRepository requisitionRepository;
    @Mock private EmailService emailService;
    @Mock private AuditLogService auditLogService;
    @Mock private TenantDataRepository tenantRepository;
    @Mock private NotificationService notificationService;
    @Mock private EmailTemplateDataRepository emailTemplateDataRepository;

    private ReferenceCheckService service;

    @BeforeEach
    void setUp() {
        TenantContext.setCurrentTenant("idc");

        service = new ReferenceCheckService();
        ReflectionTestUtils.setField(service, "referenceCheckRepository", referenceCheckRepository);
        ReflectionTestUtils.setField(service, "referenceCheckTemplateRepository", referenceCheckTemplateRepository);
        ReflectionTestUtils.setField(service, "applicationRepository", applicationRepository);
        ReflectionTestUtils.setField(service, "applicantRepository", applicantRepository);
        ReflectionTestUtils.setField(service, "jobPostingResolver", jobPostingResolver);
        ReflectionTestUtils.setField(service, "requisitionRepository", requisitionRepository);
        ReflectionTestUtils.setField(service, "emailService", emailService);
        ReflectionTestUtils.setField(service, "auditLogService", auditLogService);
        ReflectionTestUtils.setField(service, "tenantRepository", tenantRepository);
        ReflectionTestUtils.setField(service, "notificationService", notificationService);
        ReflectionTestUtils.setField(service, "reminderWindowDays", 5);
        // A real, parseable APP_URL + a tenant with a subdomain — the two preconditions
        // referenceCheckPublicLink() needs to build a real link rather than logging a failure and
        // leaving the record at PENDING_SEND.
        ReflectionTestUtils.setField(service, "appUrl", "https://shumelahire.co.za");
        // A real renderer over the real classpath default (register #141's PR A3) — these tests
        // assert exact rendered content (referee name, job title, branded HTML structure), so a
        // mocked renderer would make those assertions vacuous.
        when(emailTemplateDataRepository.findActiveByKind(any())).thenReturn(Optional.empty());
        ReflectionTestUtils.setField(service, "emailTemplateRenderer",
                new EmailTemplateRenderer(emailTemplateDataRepository, "https://shumelahire.co.za"));

        Tenant tenant = new Tenant();
        tenant.setSubdomain("idc");
        when(tenantRepository.findById("idc")).thenReturn(Optional.of(tenant));

        when(referenceCheckRepository.save(any(ReferenceCheck.class))).thenAnswer(inv -> inv.getArgument(0));
        when(referenceCheckTemplateRepository.findActive()).thenReturn(Optional.empty());
        when(emailService.sendEmail(anyString(), anyString(), anyString())).thenReturn(true);
    }

    @AfterEach
    void tearDown() {
        TenantContext.clear();
    }

    private Application applicationWithId(String id) {
        Application application = new Application();
        application.setId(id);
        application.setJobTitle("Test Role");
        return application;
    }

    private ReferenceCheck referenceCheckWithToken(String token, ReferenceCheckStatus status, LocalDateTime tokenExpiresAt) {
        ReferenceCheck rc = new ReferenceCheck();
        rc.setId("rc-1");
        rc.setApplication(applicationWithId("app-1"));
        rc.setAccessToken(token);
        rc.setStatus(status);
        rc.setTokenExpiresAt(tokenExpiresAt);
        return rc;
    }

    private ReferenceCheck overdueReferenceCheck(String id, LocalDateTime sentAt, LocalDateTime lastReminderSentAt) {
        ReferenceCheck rc = new ReferenceCheck();
        rc.setId(id);
        rc.setApplication(applicationWithId("app-1"));
        rc.setAccessToken("tok-overdue-" + id);
        rc.setRefereeName("Jane Referee");
        rc.setRefereeEmail("jane@example.com");
        rc.setStatus(ReferenceCheckStatus.SENT);
        rc.setSentAt(sentAt);
        rc.setLastReminderSentAt(lastReminderSentAt);
        rc.setRequestedBy("user-1");
        return rc;
    }

    @Test
    @DisplayName("requestAndSend generates a unique, non-blank access token and sends the email")
    void requestAndSend_generatesTokenAndSends() {
        when(applicationRepository.findById("app-1")).thenReturn(Optional.of(applicationWithId("app-1")));

        ReferenceCheck first = service.requestAndSend("app-1", "Jane Referee", "jane@example.com",
                null, "Former manager", "user-1");
        ReferenceCheck second = service.requestAndSend("app-1", "Jane Referee", "jane@example.com",
                null, "Former manager", "user-1");

        assertNotNull(first.getAccessToken());
        assertFalse(first.getAccessToken().isBlank());
        assertNotEquals(first.getAccessToken(), second.getAccessToken(), "every request gets its own token");
        assertEquals(ReferenceCheckStatus.SENT, first.getStatus());
        assertNotNull(first.getSentAt());
        verify(emailService, times(2)).sendEmail(eq("jane@example.com"), anyString(), anyString());
    }

    @Test
    @DisplayName("the self-service request email is real branded HTML, not a hand-rolled <p> string")
    void requestAndSend_sendsBrandedHtml() {
        when(applicationRepository.findById("app-1")).thenReturn(Optional.of(applicationWithId("app-1")));

        service.requestAndSend("app-1", "Jane Referee", "jane@example.com",
                null, "Former manager", "user-1");

        ArgumentCaptor<String> htmlCaptor = ArgumentCaptor.forClass(String.class);
        verify(emailService).sendEmail(eq("jane@example.com"), anyString(), htmlCaptor.capture());
        String html = htmlCaptor.getValue();
        assertTrue(html.contains("<!doctype html>"));
        assertTrue(html.contains("Jane Referee"));
        assertTrue(html.contains("Test Role"));
        assertTrue(html.contains("The ShumelaHire Team"));
        assertFalse(html.contains("Kind regards"));
    }

    @Test
    @DisplayName("requestAndSend leaves the record at PENDING_SEND, not SENT, when the email genuinely fails")
    void requestAndSend_staysPendingOnEmailFailure() {
        when(applicationRepository.findById("app-1")).thenReturn(Optional.of(applicationWithId("app-1")));
        when(emailService.sendEmail(anyString(), anyString(), anyString())).thenReturn(false);

        ReferenceCheck result = service.requestAndSend("app-1", "Jane Referee", "jane@example.com",
                null, null, "user-1");

        assertEquals(ReferenceCheckStatus.PENDING_SEND, result.getStatus());
        assertNull(result.getSentAt());
    }

    @Test
    @DisplayName("A valid token can be submitted once; the same token cannot be submitted again")
    void submitSelfServiceResponses_singleUse() {
        ReferenceCheck rc = referenceCheckWithToken("tok-123", ReferenceCheckStatus.SENT,
                LocalDateTime.now().plusDays(1));
        when(referenceCheckRepository.findByAccessToken("tok-123"))
                .thenReturn(Optional.of(rc))
                .thenReturn(Optional.of(completedCopyOf(rc)));

        ReferenceCheck completed = service.submitSelfServiceResponses("tok-123", List.of("Three years", "Strong"));
        assertEquals(ReferenceCheckStatus.COMPLETED, completed.getStatus());
        assertEquals(ReferenceCheckCompletionMethod.SELF_SERVICE, completed.getCompletionMethod());
        assertNull(completed.getCompletedByUserId(), "self-service completion has no staff actor");

        assertThrows(IllegalStateException.class,
                () -> service.submitSelfServiceResponses("tok-123", List.of("replay")),
                "a second submission on an already-completed token must be refused");
    }

    @Test
    @DisplayName("An expired token is refused even though it was never completed")
    void submitSelfServiceResponses_expiredToken() {
        ReferenceCheck rc = referenceCheckWithToken("tok-expired", ReferenceCheckStatus.SENT,
                LocalDateTime.now().minusDays(1));
        when(referenceCheckRepository.findByAccessToken("tok-expired")).thenReturn(Optional.of(rc));

        assertThrows(IllegalStateException.class,
                () -> service.submitSelfServiceResponses("tok-expired", List.of("answer")));
    }

    @Test
    @DisplayName("Phone completion stamps completionMethod=PHONE and the acting staff member")
    void submitPhoneResponses_stampsStaffActor() {
        ReferenceCheck rc = referenceCheckWithToken("tok-phone", ReferenceCheckStatus.SENT, null);
        when(referenceCheckRepository.findById("rc-1")).thenReturn(Optional.of(rc));

        ReferenceCheck completed = service.submitPhoneResponses("rc-1", List.of("Five years", "Excellent"), "staff-9");

        assertEquals(ReferenceCheckCompletionMethod.PHONE, completed.getCompletionMethod());
        assertEquals("staff-9", completed.getCompletedByUserId());
        assertEquals(ReferenceCheckStatus.COMPLETED, completed.getStatus());
    }

    @Test
    @DisplayName("Self-service and phone completion produce identically-shaped responses — one write path, not two")
    void bothCompletionPaths_produceSameResponseShape() {
        ReferenceCheck selfServiceRc = referenceCheckWithToken("tok-a", ReferenceCheckStatus.SENT,
                LocalDateTime.now().plusDays(1));
        when(referenceCheckRepository.findByAccessToken("tok-a")).thenReturn(Optional.of(selfServiceRc));
        ReferenceCheck viaSelfService = service.submitSelfServiceResponses("tok-a", List.of("A1", "A2"));

        ReferenceCheck phoneRc = referenceCheckWithToken("tok-b", ReferenceCheckStatus.SENT, null);
        when(referenceCheckRepository.findById("rc-1")).thenReturn(Optional.of(phoneRc));
        ReferenceCheck viaPhone = service.submitPhoneResponses("rc-1", List.of("A1", "A2"), "staff-1");

        assertEquals(viaSelfService.getResponses().size(), viaPhone.getResponses().size());
        assertEquals(viaSelfService.getResponses().get(0).getQuestionText(),
                viaPhone.getResponses().get(0).getQuestionText());
        assertEquals(viaSelfService.getResponses().get(0).getAnswerText(), "A1");
        assertEquals(viaPhone.getResponses().get(0).getAnswerText(), "A1");
    }

    @Test
    @DisplayName("Pipeline gate: throws when fewer reference checks are completed than required, defaulting to 2")
    void enforceReferenceCheckCompletion_throwsWhenShortOfDefault() {
        Application application = applicationWithId("app-1");
        when(jobPostingResolver.resolve(application)).thenReturn(Optional.empty());
        when(referenceCheckRepository.findByApplicationIdOrderByCreatedAtDesc("app-1"))
                .thenReturn(List.of(completed("rc-1"), sent("rc-2")));

        IllegalStateException ex = assertThrows(IllegalStateException.class,
                () -> service.enforceReferenceCheckCompletion(application));
        assertTrue(ex.getMessage().contains("1 of 2"), "message should name the actual shortfall: " + ex.getMessage());
    }

    @Test
    @DisplayName("Pipeline gate: passes once enough reference checks are COMPLETED")
    void enforceReferenceCheckCompletion_passesWhenSatisfied() {
        Application application = applicationWithId("app-1");
        when(jobPostingResolver.resolve(application)).thenReturn(Optional.empty());
        when(referenceCheckRepository.findByApplicationIdOrderByCreatedAtDesc("app-1"))
                .thenReturn(List.of(completed("rc-1"), completed("rc-2")));

        assertDoesNotThrow(() -> service.enforceReferenceCheckCompletion(application));
    }

    @Test
    @DisplayName("Pipeline gate: SENT/PENDING_SEND records never count toward the required total")
    void enforceReferenceCheckCompletion_ignoresUncompletedStatuses() {
        Application application = applicationWithId("app-1");
        when(jobPostingResolver.resolve(application)).thenReturn(Optional.empty());
        when(referenceCheckRepository.findByApplicationIdOrderByCreatedAtDesc("app-1"))
                .thenReturn(List.of(completed("rc-1"), sent("rc-2"), pending("rc-3")));

        assertThrows(IllegalStateException.class, () -> service.enforceReferenceCheckCompletion(application));
    }

    @Test
    @DisplayName("Pipeline gate: respects a requisition's own configured count instead of the default of 2")
    void enforceReferenceCheckCompletion_respectsConfiguredCount() {
        Application application = applicationWithId("app-1");
        JobPosting jobPosting = new JobPosting();
        jobPosting.setRequisitionId("req-1");
        when(jobPostingResolver.resolve(application)).thenReturn(Optional.of(jobPosting));

        Requisition requisition = new Requisition();
        requisition.setRequiredReferenceCheckCount(1);
        when(requisitionRepository.findById("req-1")).thenReturn(Optional.of(requisition));

        when(referenceCheckRepository.findByApplicationIdOrderByCreatedAtDesc("app-1"))
                .thenReturn(List.of(completed("rc-1")));

        assertDoesNotThrow(() -> service.enforceReferenceCheckCompletion(application),
                "one completed check should satisfy a requisition configured to require only one");
    }

    @Test
    @DisplayName("updateQuestions saves a trimmed, non-blank question set and returns it")
    void updateQuestions_savesTrimmedQuestions() {
        when(referenceCheckTemplateRepository.save(any(ReferenceCheckTemplate.class)))
                .thenAnswer(inv -> {
                    ReferenceCheckTemplate t = inv.getArgument(0);
                    t.setId("default");
                    return t;
                });

        List<String> saved = service.updateQuestions(
                List.of("  Did they meet deadlines?  ", "", "   ", "Would you rehire them?"), "user-9");

        assertEquals(List.of("Did they meet deadlines?", "Would you rehire them?"), saved);
        ArgumentCaptor<ReferenceCheckTemplate> captor = ArgumentCaptor.forClass(ReferenceCheckTemplate.class);
        verify(referenceCheckTemplateRepository).save(captor.capture());
        assertEquals("user-9", captor.getValue().getUpdatedByUserId());
        assertNotNull(captor.getValue().getUpdatedAt());
    }

    @Test
    @DisplayName("updateQuestions rejects a list that is empty, or blank once trimmed")
    void updateQuestions_rejectsBlankList() {
        assertThrows(IllegalArgumentException.class, () -> service.updateQuestions(List.of(), "user-9"));
        assertThrows(IllegalArgumentException.class, () -> service.updateQuestions(List.of("   ", ""), "user-9"));
        assertThrows(IllegalArgumentException.class, () -> service.updateQuestions(null, "user-9"));
        verify(referenceCheckTemplateRepository, never()).save(any());
    }

    @Test
    @DisplayName("sendOverdueReminders emails the referee once and notifies the recruiter the first time a check crosses the window")
    void sendOverdueReminders_firstTime_emailsAndNotifies() {
        ReferenceCheck rc = overdueReferenceCheck("rc-overdue-1", LocalDateTime.now().minusDays(6), null);
        when(referenceCheckRepository.findSentBefore(any())).thenReturn(List.of(rc));
        when(applicationRepository.findById("app-1")).thenReturn(Optional.of(applicationWithId("app-1")));

        service.sendOverdueReminders();

        ArgumentCaptor<String> htmlCaptor = ArgumentCaptor.forClass(String.class);
        verify(emailService).sendEmail(eq("jane@example.com"), contains("Reminder"), htmlCaptor.capture());
        assertNotNull(rc.getLastReminderSentAt());
        verify(notificationService).sendInternalNotification(eq("user-1"), anyString(), anyString(),
                eq(NotificationType.REFERENCE_CHECK_NO_RESPONSE), eq(NotificationPriority.MEDIUM));

        String html = htmlCaptor.getValue();
        assertTrue(html.contains("<!doctype html>"));
        assertTrue(html.contains("Jane Referee"));
        assertTrue(html.contains("The ShumelaHire Team"));
    }

    @Test
    @DisplayName("sendOverdueReminders does not re-email a referee already reminded, but keeps notifying the recruiter")
    void sendOverdueReminders_alreadyReminded_onlyNotifiesRecruiter() {
        ReferenceCheck rc = overdueReferenceCheck("rc-overdue-2", LocalDateTime.now().minusDays(10),
                LocalDateTime.now().minusDays(5));
        when(referenceCheckRepository.findSentBefore(any())).thenReturn(List.of(rc));
        when(applicationRepository.findById("app-1")).thenReturn(Optional.of(applicationWithId("app-1")));

        service.sendOverdueReminders();

        verify(emailService, never()).sendEmail(anyString(), anyString(), anyString());
        verify(notificationService).sendInternalNotification(eq("user-1"), anyString(), anyString(),
                eq(NotificationType.REFERENCE_CHECK_NO_RESPONSE), eq(NotificationPriority.MEDIUM));
    }

    @Test
    @DisplayName("sendOverdueReminders leaves lastReminderSentAt null when the reminder email fails, so the next sweep retries")
    void sendOverdueReminders_emailFails_doesNotMarkAsReminded() {
        ReferenceCheck rc = overdueReferenceCheck("rc-overdue-3", LocalDateTime.now().minusDays(6), null);
        when(referenceCheckRepository.findSentBefore(any())).thenReturn(List.of(rc));
        when(applicationRepository.findById("app-1")).thenReturn(Optional.of(applicationWithId("app-1")));
        when(emailService.sendEmail(anyString(), anyString(), anyString())).thenReturn(false);

        service.sendOverdueReminders();

        assertNull(rc.getLastReminderSentAt());
        verify(notificationService).sendInternalNotification(eq("user-1"), anyString(), contains("failed to send"),
                eq(NotificationType.REFERENCE_CHECK_NO_RESPONSE), eq(NotificationPriority.MEDIUM));
    }

    private ReferenceCheck completed(String id) {
        ReferenceCheck rc = new ReferenceCheck();
        rc.setId(id);
        rc.setStatus(ReferenceCheckStatus.COMPLETED);
        return rc;
    }

    private ReferenceCheck sent(String id) {
        ReferenceCheck rc = new ReferenceCheck();
        rc.setId(id);
        rc.setStatus(ReferenceCheckStatus.SENT);
        return rc;
    }

    private ReferenceCheck pending(String id) {
        ReferenceCheck rc = new ReferenceCheck();
        rc.setId(id);
        rc.setStatus(ReferenceCheckStatus.PENDING_SEND);
        return rc;
    }

    private ReferenceCheck completedCopyOf(ReferenceCheck rc) {
        ReferenceCheck copy = new ReferenceCheck();
        copy.setId(rc.getId());
        copy.setAccessToken(rc.getAccessToken());
        copy.setStatus(ReferenceCheckStatus.COMPLETED);
        copy.setTokenExpiresAt(rc.getTokenExpiresAt());
        return copy;
    }
}
