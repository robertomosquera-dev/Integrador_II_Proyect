package com.bup.notification.dto;

import java.time.Instant;
import java.util.UUID;

public record QueuedDelivery(
        UUID id,
        UUID leaseId,
        UUID userId,
        UUID challengeId,
        String purpose,
        Instant expiresAt,
        String type,
        String payload,
        String recipient,
        String subject,
        String html,
        String providerPayload,
        int attempts) {}
