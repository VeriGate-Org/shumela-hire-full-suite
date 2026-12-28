package com.arthmatic.shumelahire.controller;

import com.arthmatic.shumelahire.dto.NotificationResponse;
import com.arthmatic.shumelahire.entity.Notification;
import com.arthmatic.shumelahire.entity.NotificationType;
import com.arthmatic.shumelahire.entity.User;
import com.arthmatic.shumelahire.repository.UserDataRepository;
import com.arthmatic.shumelahire.service.NotificationService;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;

import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Register #129 PR A: {@code GET /api/notifications} used to serialize the raw {@link Notification}
 * entity — carrying dead styling metadata ({@code cssClass}/{@code icon}/{@code description} off
 * {@link NotificationType}) nothing on the frontend reads. Pins the response shape onto
 * {@link NotificationResponse} instead.
 */
@ExtendWith(MockitoExtension.class)
class NotificationControllerTest {

    @Mock
    private NotificationService notificationService;

    @Mock
    private UserDataRepository userRepository;

    @InjectMocks
    private NotificationController controller;

    private final ObjectMapper objectMapper = new ObjectMapper().registerModule(new JavaTimeModule());

    private Authentication authenticationFor(User user) {
        Authentication authentication = mock(Authentication.class);
        when(authentication.getPrincipal()).thenReturn(user);
        return authentication;
    }

    private Notification notification() {
        Notification notification = new Notification();
        notification.setId("notif-1");
        notification.setType(NotificationType.APPLICATION_SUBMITTED);
        notification.setTitle("Application Submitted Successfully");
        notification.setMessage("Your application has been received.");
        notification.setIsRead(false);
        notification.setCreatedAt(LocalDateTime.of(2026, 12, 1, 9, 0));
        notification.setActionUrl("/applications/app-1");
        notification.setActionLabel("View application");
        return notification;
    }

    @Test
    @DisplayName("getNotifications returns NotificationResponse rows, not the raw entity")
    void returnsResponseDtoRows() {
        User user = new User();
        user.setId("user-1");
        when(notificationService.getNotificationsForUser("user-1", PageRequest.of(0, 20,
                org.springframework.data.domain.Sort.by(org.springframework.data.domain.Sort.Direction.DESC, "createdAt"))))
                .thenReturn(new PageImpl<>(List.of(notification())));

        ResponseEntity<?> response = controller.getNotifications(authenticationFor(user), 0, 20, "createdAt,desc");

        assertEquals(200, response.getStatusCode().value());
        assertTrue(response.getBody() instanceof org.springframework.data.domain.Page);
        org.springframework.data.domain.Page<?> page = (org.springframework.data.domain.Page<?>) response.getBody();
        Object row = page.getContent().get(0);
        assertTrue(row instanceof NotificationResponse, "row should be the response DTO, not the raw entity");
        NotificationResponse dto = (NotificationResponse) row;
        assertEquals("notif-1", dto.id());
        assertEquals(NotificationType.APPLICATION_SUBMITTED, dto.type());
        assertEquals("Application Submitted Successfully", dto.title());
    }

    @Test
    @DisplayName("the dead styling metadata — cssClass, icon, description — never reaches the wire")
    void neverSerializesDeadStylingMetadata() throws Exception {
        NotificationResponse dto = NotificationResponse.from(notification());

        String json = objectMapper.writeValueAsString(dto);

        assertFalse(json.contains("cssClass"), "the DTO must not carry NotificationType's dead cssClass");
        assertFalse(json.contains("bg-blue-100"), "no stock Tailwind class should reach the wire");
        assertFalse(json.toLowerCase().contains("\"description\""), "the dead description field must not appear");
        assertTrue(json.contains("notif-1"));
        assertTrue(json.contains("APPLICATION_SUBMITTED"));
    }
}
