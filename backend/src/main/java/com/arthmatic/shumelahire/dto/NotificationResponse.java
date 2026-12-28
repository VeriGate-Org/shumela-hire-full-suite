package com.arthmatic.shumelahire.dto;

import com.arthmatic.shumelahire.entity.Notification;
import com.arthmatic.shumelahire.entity.NotificationType;

import java.time.LocalDateTime;

/**
 * Register #129: what {@code GET /api/notifications} actually serves, replacing a raw
 * {@link Notification} entity on the wire. The entity (and {@link NotificationType}, through it)
 * carries styling metadata — {@code cssClass}, {@code icon}, {@code description} — that used to
 * travel over the wire for nothing: {@code src/components/chrome/notifications.ts}'s own
 * {@code toneFor()} computes the real, brand-correct, tested tone independently and never reads
 * any of it. This DTO only carries what the frontend's {@code BackendNotification} type actually
 * maps.
 */
public record NotificationResponse(
        String id,
        NotificationType type,
        String title,
        String message,
        Boolean isRead,
        LocalDateTime createdAt,
        String actionUrl,
        String actionLabel) {

    public static NotificationResponse from(Notification notification) {
        return new NotificationResponse(
                notification.getId(),
                notification.getType(),
                notification.getTitle(),
                notification.getMessage(),
                notification.getIsRead(),
                notification.getCreatedAt(),
                notification.getActionUrl(),
                notification.getActionLabel());
    }
}
