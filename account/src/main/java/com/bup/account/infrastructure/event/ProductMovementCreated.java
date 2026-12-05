package com.bup.account.infrastructure.event;

import java.time.Instant;
import java.util.UUID;

/** Kafka v1 fact. The owner stays inside the platform. */
public record ProductMovementCreated(UUID eventId, String eventType, int eventVersion, Instant occurredAt,
        UUID ownerUserId, UUID productId, UUID movementId, UUID operationId, String operationType,
        String direction, String amount, String currency, String balanceAfter, String counterpartyCip,
        String description) {
    public static final String TOPIC = "account.movements.created";
    public static final String TYPE = "PRODUCT_MOVEMENT_CREATED";

    public PublicEvent publicEvent() {
        return new PublicEvent(eventId, eventType, eventVersion, occurredAt,
                new Data(movementId, operationId, productId, operationType, direction, amount, currency,
                        balanceAfter, counterpartyCip, description));
    }

    public record PublicEvent(UUID eventId, String eventType, int eventVersion, Instant occurredAt, Data data) {}
    public record Data(UUID movementId, UUID operationId, UUID productId, String operationType,
            String direction, String amount, String currency, String balanceAfter, String counterpartyCip,
            String description) {}
}
