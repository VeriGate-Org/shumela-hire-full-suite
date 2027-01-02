package com.arthmatic.shumelahire.service;

import com.arthmatic.shumelahire.entity.Applicant;
import com.arthmatic.shumelahire.entity.Application;
import com.arthmatic.shumelahire.entity.Interview;
import com.arthmatic.shumelahire.entity.Notification;
import com.arthmatic.shumelahire.entity.NotificationChannel;
import com.arthmatic.shumelahire.entity.NotificationType;
import com.arthmatic.shumelahire.repository.ApplicantDataRepository;
import com.arthmatic.shumelahire.repository.EmailTemplateDataRepository;
import com.arthmatic.shumelahire.repository.NotificationDataRepository;
import com.arthmatic.shumelahire.repository.UserDataRepository;
import com.arthmatic.shumelahire.service.email.EmailTemplateRenderer;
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
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Who hears that a candidate did not attend, and what they are told.
 *
 * <p>Register #131 shipped this notifying the booking coordinator only, on the reasoning that a
 * no-show is an assertion about conduct rather than a logistics change. <b>Arthur reversed that on
 * 28 Dec: the candidate is emailed.</b> The concern behind the original default was real, so it is
 * answered in the wording instead of by silence — the message reports what the record says rather
 * than asserting what the candidate did, states plainly that no decision has been taken, and gives
 * them a route to correct it.
 *
 * <p>These also pin the delivery channel per recipient, which is the part that was wrong.
 * {@code sendNotificationDirect} resolves its recipient through {@code applicantRepository} and
 * throws — caught and logged — when the id is not an applicant. A coordinator is a {@code User}, so
 * register #131's coordinator notice went straight into that swallowed path and reached nobody. It
 * now goes through {@code sendInternalNotification}, like every other internal notice in this class.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class InterviewNoShowNotificationTest {

    @Mock private NotificationDataRepository notificationRepository;
    @Mock private ApplicantDataRepository applicantRepository;
    @Mock private UserDataRepository userRepository;
    @Mock private EmailService emailService;
    @Mock private EmailTemplateDataRepository emailTemplateDataRepository;

    private NotificationService service;

    private static final String COORDINATOR = "coordinator-1";
    private static final String APPLICANT = "applicant-1";

    private Interview interview;

    @BeforeEach
    void setUp() {
        service = new NotificationService();
        ReflectionTestUtils.setField(service, "notificationRepository", notificationRepository);
        ReflectionTestUtils.setField(service, "applicantRepository", applicantRepository);
        ReflectionTestUtils.setField(service, "userRepository", userRepository);
        ReflectionTestUtils.setField(service, "emailService", emailService);
        ReflectionTestUtils.setField(service, "emailEnabled", true);
        // A real renderer over the real classpath default (register #141's PR A3) — this test's
        // whole point is pinning exact, non-accusatory wording, so mocking the renderer's output
        // would make that assertion vacuous.
        when(emailTemplateDataRepository.findActiveByKind(any())).thenReturn(Optional.empty());
        ReflectionTestUtils.setField(service, "emailTemplateRenderer",
                new EmailTemplateRenderer(emailTemplateDataRepository, "https://dev.shumelahire.co.za"));
        when(notificationRepository.save(any(Notification.class))).thenAnswer(i -> i.getArgument(0));

        Applicant applicant = new Applicant();
        applicant.setId(APPLICANT);
        applicant.setName("Thandi Mahlangu");
        applicant.setEmail("thandi@example.com");
        when(applicantRepository.findById(APPLICANT)).thenReturn(Optional.of(applicant));
        // Deliberately NOT stubbed for the coordinator: they are not an applicant, which is exactly
        // the condition that silently swallowed the notice before.

        Application application = new Application();
        application.setId("app-1");
        application.setApplicant(applicant);
        application.setJobTitle("HR Business Partner");

        interview = new Interview();
        interview.setId("interview-1");
        interview.setApplication(application);
        interview.setCreatedBy(COORDINATOR);
        interview.setScheduledAt(LocalDateTime.now().minusDays(1));
        interview.setDurationMinutes(60);
    }

    private List<Notification> saved() {
        ArgumentCaptor<Notification> captor = ArgumentCaptor.forClass(Notification.class);
        verify(notificationRepository, org.mockito.Mockito.atLeastOnce()).save(captor.capture());
        return captor.getAllValues();
    }

    private Notification to(String recipientId) {
        return saved().stream()
                .filter(n -> recipientId.equals(n.getRecipientId()))
                .findFirst()
                .orElseThrow(() -> new AssertionError("nothing was sent to " + recipientId
                        + "; recipients were " + saved().stream().map(Notification::getRecipientId).toList()));
    }

    @Test
    @DisplayName("The candidate is told, by email")
    void theCandidateIsTold() {
        service.notifyInterviewNoShow(interview, "panelist-1");

        Notification candidate = to(APPLICANT);
        assertEquals(NotificationType.INTERVIEW_NO_SHOW, candidate.getType());
        assertEquals(NotificationChannel.EMAIL, candidate.getChannel());
    }

    @Test
    @DisplayName("The coordinator is told too — through the channel that actually reaches a User")
    void theCoordinatorIsTold() {
        service.notifyInterviewNoShow(interview, "panelist-1");

        // Fails against register #131 as shipped: sendNotificationDirect looked the coordinator up
        // as an applicant, found nothing, and swallowed the exception, so no notification was ever
        // saved for them.
        Notification coordinator = to(COORDINATOR);
        assertEquals(NotificationChannel.IN_APP, coordinator.getChannel());
        assertEquals(NotificationType.INTERVIEW_NO_SHOW, coordinator.getType());
    }

    @Test
    @DisplayName("The candidate is not accused — the message reports the record and offers a correction")
    void theWordingIsNotAnAccusation() {
        service.notifyInterviewNoShow(interview, "panelist-1");

        String message = to(APPLICANT).getMessage();
        assertTrue(message.contains("Our records show"),
                "states what the record says rather than asserting what they did: " + message);
        assertTrue(message.contains("No decision has been made"),
                "marking a no-show decides nothing, and the candidate must not infer otherwise: " + message);
        assertTrue(message.contains("recorded in error"),
                "a candidate who could not attend needs a route to correct this: " + message);
    }

    @Test
    @DisplayName("Both messages name the role and the date, so neither is ambiguous")
    void bothNameTheRoleAndDate() {
        service.notifyInterviewNoShow(interview, "panelist-1");

        for (String recipient : List.of(APPLICANT, COORDINATOR)) {
            String message = to(recipient).getMessage();
            assertTrue(message.contains("HR Business Partner"), recipient + ": " + message);
            assertTrue(message.contains(interview.getScheduledAt().toLocalDate().toString()),
                    recipient + ": " + message);
        }
    }

    @Test
    @DisplayName("Marking your own interview does not notify you about it, but still tells the candidate")
    void noSelfNotificationForTheCoordinator() {
        service.notifyInterviewNoShow(interview, COORDINATOR);

        List<String> recipients = saved().stream().map(Notification::getRecipientId).toList();
        assertTrue(recipients.contains(APPLICANT), "the candidate is told regardless of who marked it");
        assertTrue(!recipients.contains(COORDINATOR),
                "notifying somebody about their own action is noise: " + recipients);
    }

    @Test
    @DisplayName("An interview with no application still notifies the coordinator rather than throwing")
    void missingApplicationDoesNotBreakTheCoordinatorNotice() {
        interview.setApplication(null);

        service.notifyInterviewNoShow(interview, "panelist-1");

        // The candidate cannot be reached without an application; the coordinator still must be.
        assertEquals(NotificationChannel.IN_APP, to(COORDINATOR).getChannel());
    }
}
