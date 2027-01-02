package com.arthmatic.shumelahire.service;

import com.arthmatic.shumelahire.entity.*;
import com.arthmatic.shumelahire.repository.ApplicantDataRepository;
import com.arthmatic.shumelahire.repository.NotificationDataRepository;
import com.arthmatic.shumelahire.service.email.EmailTemplateRenderer;
import com.arthmatic.shumelahire.service.email.EmailTemplateRenderer.RenderedEmail;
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
 * Register #141: every real email-bound body in {@link NotificationService} now comes from
 * {@link EmailTemplateRenderer} rather than being hand-built per composer — this test pins the
 * plumbing around that, not any one kind's content (that is {@code EmailTemplateDefaultsTest}'s
 * job). The thing worth pinning here: the rendered HTML goes to the email, while the plain {@code
 * Notification.message} stored for the in-app notification center gets the rendered plain-text
 * alternative instead — {@code GET /api/notifications} returns EMAIL and IN_APP rows through the
 * same field with no channel filter, so a regression here would leak HTML into the notification
 * bell.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class NotificationServiceEmailBrandingTest {

    @Mock private NotificationDataRepository notificationRepository;
    @Mock private ApplicantDataRepository applicantRepository;
    @Mock private EmailService emailService;
    @Mock private AuditLogService auditLogService;
    @Mock private EmailTemplateRenderer emailTemplateRenderer;

    private NotificationService service;

    @BeforeEach
    void setUp() {
        service = new NotificationService();
        ReflectionTestUtils.setField(service, "notificationRepository", notificationRepository);
        ReflectionTestUtils.setField(service, "applicantRepository", applicantRepository);
        ReflectionTestUtils.setField(service, "emailService", emailService);
        ReflectionTestUtils.setField(service, "auditLogService", auditLogService);
        ReflectionTestUtils.setField(service, "emailTemplateRenderer", emailTemplateRenderer);
        ReflectionTestUtils.setField(service, "emailEnabled", true);
        ReflectionTestUtils.setField(service, "sqsEnabled", false);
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
    @DisplayName("the renderer's HTML goes to the email, while the saved Notification.message gets its plain-text alternative")
    void rendererHtmlGoesToEmailPlainTextGoesToNotification() {
        Applicant applicant = applicant("applicant-1", "thandiwe@example.co.za");
        Application application = applicationFor(applicant);
        when(applicantRepository.findById("applicant-1")).thenReturn(Optional.of(applicant));
        when(emailTemplateRenderer.render(eq(EmailTemplateKind.APPLICATION_SUBMITTED), any(), isNull()))
                .thenReturn(new RenderedEmail("Application Submitted Successfully",
                        "<!doctype html><html>Dear Thandiwe, re Investment Analyst</html>",
                        "Dear Thandiwe, re Investment Analyst"));

        service.notifyApplicationSubmitted(application);

        ArgumentCaptor<String> htmlCaptor = ArgumentCaptor.forClass(String.class);
        verify(emailService).sendEmail(eq("thandiwe@example.co.za"),
                eq("Application Submitted Successfully"), htmlCaptor.capture());
        assertTrue(htmlCaptor.getValue().contains("<!doctype html>"));

        ArgumentCaptor<Notification> notificationCaptor = ArgumentCaptor.forClass(Notification.class);
        verify(notificationRepository).save(notificationCaptor.capture());
        String savedMessage = notificationCaptor.getValue().getMessage();
        assertFalse(savedMessage.contains("<"), "the in-app/stored message must stay plain text, not HTML");
        assertEquals("Dear Thandiwe, re Investment Analyst", savedMessage);
    }

    @Test
    @DisplayName("a bespoke kind (offer extended) still goes through the same renderer, not a hand-built layout")
    void bespokeKindStillGoesThroughTheRenderer() {
        Applicant applicant = applicant("applicant-2", "thandiwe@example.co.za");
        Application application = applicationFor(applicant);
        Offer offer = new Offer();
        offer.setApplication(application);
        offer.setOfferNumber("OFF-1");
        offer.setJobTitle("Investment Analyst");
        offer.setDepartment("Corporate Finance");
        when(applicantRepository.findById("applicant-2")).thenReturn(Optional.of(applicant));
        when(emailTemplateRenderer.render(eq(EmailTemplateKind.OFFER_EXTENDED), any(), isNull()))
                .thenReturn(new RenderedEmail("Job Offer Extended",
                        "<html>Congratulations — Investment Analyst, Corporate Finance</html>",
                        "Congratulations — Investment Analyst, Corporate Finance"));

        service.notifyOfferExtended(offer);

        ArgumentCaptor<String> htmlCaptor = ArgumentCaptor.forClass(String.class);
        verify(emailService).sendEmail(eq("thandiwe@example.co.za"), eq("Job Offer Extended"), htmlCaptor.capture());
        String html = htmlCaptor.getValue();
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
        when(emailTemplateRenderer.render(eq(EmailTemplateKind.APPLICATION_SUBMITTED), any(), isNull()))
                .thenReturn(new RenderedEmail("Application Submitted Successfully", "<html></html>", "plain"));

        service.notifyApplicationSubmitted(application);

        verifyNoInteractions(emailService);
    }
}
