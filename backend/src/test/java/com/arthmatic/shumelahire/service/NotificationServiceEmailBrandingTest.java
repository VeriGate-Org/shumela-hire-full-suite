package com.arthmatic.shumelahire.service;

import com.arthmatic.shumelahire.entity.*;
import com.arthmatic.shumelahire.repository.ApplicantDataRepository;
import com.arthmatic.shumelahire.repository.NotificationDataRepository;
import com.arthmatic.shumelahire.service.integration.EmailService;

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
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Register #127 PR B: every real email-bound body in {@link NotificationService} now goes out
 * through {@code EmailBrandKit} instead of raw plain text, while the plain {@code
 * Notification.message} stored for the in-app notification center stays untouched — {@code GET
 * /api/notifications} returns EMAIL and IN_APP rows through the same field with no channel
 * filter, so a naive swap would have leaked HTML into the notification bell.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class NotificationServiceEmailBrandingTest {

    @Mock private NotificationDataRepository notificationRepository;
    @Mock private ApplicantDataRepository applicantRepository;
    @Mock private EmailService emailService;
    @Mock private AuditLogService auditLogService;

    private NotificationService service;

    @BeforeEach
    void setUp() {
        service = new NotificationService();
        ReflectionTestUtils.setField(service, "notificationRepository", notificationRepository);
        ReflectionTestUtils.setField(service, "applicantRepository", applicantRepository);
        ReflectionTestUtils.setField(service, "emailService", emailService);
        ReflectionTestUtils.setField(service, "auditLogService", auditLogService);
        ReflectionTestUtils.setField(service, "emailEnabled", true);
        ReflectionTestUtils.setField(service, "sqsEnabled", false);
        ReflectionTestUtils.setField(service, "appUrl", "https://dev.shumelahire.co.za");
        when(notificationRepository.save(any(Notification.class))).thenAnswer(inv -> inv.getArgument(0));
    }

    private Applicant applicant(String id, String email) {
        Applicant applicant = new Applicant();
        applicant.setId(id);
        applicant.setEmail(email);
        applicant.setName("Thandiwe");
        applicant.setSurname("Nkosi");
        return applicant;
    }

    private Application applicationFor(Applicant applicant) {
        Application application = new Application();
        application.setId("app-1");
        application.setApplicant(applicant);
        application.setJobTitle("Investment Analyst");
        application.setDepartment("Corporate Finance");
        application.setSubmittedAt(LocalDateTime.now());
        return application;
    }

    @Test
    @DisplayName("a generic composer's email is real branded HTML, but the saved Notification.message stays plain")
    void genericComposerSendsBrandedHtmlButSavesPlainMessage() {
        Applicant applicant = applicant("applicant-1", "thandiwe@example.co.za");
        Application application = applicationFor(applicant);
        when(applicantRepository.findById("applicant-1")).thenReturn(Optional.of(applicant));

        service.notifyApplicationSubmitted(application);

        ArgumentCaptor<String> htmlCaptor = ArgumentCaptor.forClass(String.class);
        verify(emailService).sendEmail(eq("thandiwe@example.co.za"), anyString(), htmlCaptor.capture());
        String html = htmlCaptor.getValue();
        assertTrue(html.contains("<!doctype html>"));
        assertTrue(html.contains("Investment Analyst"));
        assertTrue(html.contains("The ShumelaHire Team"));
        assertFalse(html.contains("HR Team"));

        ArgumentCaptor<Notification> notificationCaptor = ArgumentCaptor.forClass(Notification.class);
        verify(notificationRepository).save(notificationCaptor.capture());
        String savedMessage = notificationCaptor.getValue().getMessage();
        assertFalse(savedMessage.contains("<p"), "the in-app/stored message must stay plain text, not HTML");
        assertTrue(savedMessage.contains("Investment Analyst"));
    }

    @Test
    @DisplayName("a bespoke composer (offer extended) sends its own hand-built layout, not the generic conversion")
    void bespokeComposerSendsItsOwnLayout() {
        Applicant applicant = applicant("applicant-2", "thandiwe@example.co.za");
        Application application = applicationFor(applicant);
        Offer offer = new Offer();
        offer.setApplication(application);
        offer.setOfferNumber("OFF-1");
        offer.setJobTitle("Investment Analyst");
        offer.setDepartment("Corporate Finance");
        when(applicantRepository.findById("applicant-2")).thenReturn(Optional.of(applicant));

        service.notifyOfferExtended(offer);

        ArgumentCaptor<String> htmlCaptor = ArgumentCaptor.forClass(String.class);
        verify(emailService).sendEmail(eq("thandiwe@example.co.za"), anyString(), htmlCaptor.capture());
        String html = htmlCaptor.getValue();
        assertTrue(html.contains("Congratulations — we have an offer for you"));
        assertTrue(html.contains("Investment Analyst"));
        assertTrue(html.contains("Corporate Finance"));
    }

    @Test
    @DisplayName("email disabled still skips sending, same as before this change")
    void emailDisabledStillSkipsSending() {
        ReflectionTestUtils.setField(service, "emailEnabled", false);
        Applicant applicant = applicant("applicant-3", "thandiwe@example.co.za");
        Application application = applicationFor(applicant);
        when(applicantRepository.findById("applicant-3")).thenReturn(Optional.of(applicant));

        service.notifyApplicationSubmitted(application);

        verifyNoInteractions(emailService);
    }
}
