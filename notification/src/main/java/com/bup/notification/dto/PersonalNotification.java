package com.bup.notification.dto;

import java.time.Instant;
import java.util.UUID;

public record PersonalNotification(UUID id, Type type, String title, String message,
        UUID operationId, UUID productId, Instant createdAt, Instant readAt) {
    public enum Type { MOVEMENT_DEBITED, MOVEMENT_CREDITED, WELCOME, ACCOUNT_STATUS_CHANGED }
}
