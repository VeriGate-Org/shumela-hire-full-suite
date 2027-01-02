package com.arthmatic.shumelahire.service;

import com.arthmatic.shumelahire.entity.Notification;
import com.arthmatic.shumelahire.entity.NotificationChannel;
import com.arthmatic.shumelahire.entity.User;
import com.arthmatic.shumelahire.repository.EmailTemplateDataRepository;
import com.arthmatic.shumelahire.repository.UserDataRepository;
import com.arthmatic.shumelahire.repository.NotificationDataRepository;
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

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * The three shortlist-approval notifications go to both channels in-app and email, unlike the
 * three generic approval methods they sit beside (left in-app-only, since changing those would
 * also change behaviour for the unrelated requisition/offer approval flows that already call
 * them).
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class NotificationServiceShortlistTest {

    @Mock private NotificationDataRepository notificationRepository;
    @Mock private UserDataRepository userRepository;
    @Mock private EmailService emailService;
    @Mock private EmailTemplateDataRepository emailTemplateDataRepository;

    private NotificationService service;

    @BeforeEach
    void setUp() {
        service = new NotificationService();
        ReflectionTestUtils.setField(service, "notificationRepository", notificationRepository);
        ReflectionTestUtils.setField(service, "userRepository", userRepository);
        ReflectionTestUtils.setField(service, "emailService", emailService);
        ReflectionTestUtils.setField(service, "emailEnabled", true);
        // A real renderer over the real classpath default (register #141's PR A3) — these
        // assertions check the actual candidate name/reason text made it into the email, so
        // mocking the renderer's output would make that check vacuous.
        when(emailTemplateDataRepository.findActiveByKind(any())).thenReturn(Optional.empty());
        ReflectionTestUtils.setField(service, "emailTemplateRenderer",
                new EmailTemplateRenderer(emailTemplateDataRepository, "https://dev.shumelahire.co.za"));
        when(notificationRepository.save(any(Notification.class))).thenAnswer(inv -> inv.getArgument(0));
    }

    private User userWithEmail(String email) {
        User user = new User();
        user.setEmail(email);
        return user;
    }

    @Test
    @DisplayName("Approval-required reaches the Hiring Manager both in-app and by email")
    void approvalRequiredReachesBothChannels() {
        when(userRepository.findById("hm-1")).thenReturn(Optional.of(userWithEmail("hm@example.co.za")));

        service.notifyShortlistApprovalRequired("hm-1", "Thandi Nkosi", "Investment Analyst");

        ArgumentCaptor<Notification> captor = ArgumentCaptor.forClass(Notification.class);
        verify(notificationRepository).save(captor.capture());
        assertEquals("hm-1", captor.getValue().getRecipientId());
        assertEquals(NotificationChannel.IN_APP, captor.getValue().getChannel());
        assertTrue(captor.getValue().getMessage().contains("Thandi Nkosi"));

        verify(emailService).sendEmail(eq("hm@example.co.za"), anyString(), contains("Thandi Nkosi"));
    }

    @Test
    @DisplayName("Approved and rejected notifications reach the requester both in-app and by email")
    void approvedAndRejectedReachBothChannels() {
        when(userRepository.findById("recruiter-1")).thenReturn(Optional.of(userWithEmail("recruiter@example.co.za")));

        service.notifyShortlistApproved("recruiter-1", "Thandi Nkosi", "Investment Analyst");
        service.notifyShortlistRejected("recruiter-1", "Thandi Nkosi", "Investment Analyst", "Not aligned with the brief");

        verify(notificationRepository, times(2)).save(any(Notification.class));
        verify(emailService).sendEmail(eq("recruiter@example.co.za"), anyString(), contains("approved"));
        verify(emailService).sendEmail(eq("recruiter@example.co.za"), anyString(), contains("Not aligned with the brief"));
    }

    @Test
    @DisplayName("No email address on record means no email attempt — the in-app notification still lands")
    void noEmailAddressSkipsEmailOnly() {
        when(userRepository.findById("hm-1")).thenReturn(Optional.of(userWithEmail(null)));

        service.notifyShortlistApprovalRequired("hm-1", "Thandi Nkosi", "Investment Analyst");

        verify(notificationRepository).save(any(Notification.class));
        verifyNoInteractions(emailService);
    }

    @Test
    @DisplayName("An unresolvable user id is silent rather than throwing — still saves nothing it can't address")
    void unresolvableUserIsSilent() {
        when(userRepository.findById("ghost")).thenReturn(Optional.empty());

        assertDoesNotThrow(() ->
                service.notifyShortlistApprovalRequired("ghost", "Thandi Nkosi", "Investment Analyst"));

        verify(notificationRepository).save(any(Notification.class));
        verifyNoInteractions(emailService);
    }
}
