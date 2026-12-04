package com.bup.notification.service;

import org.springframework.stereotype.Service;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.*;

import java.time.*;
import java.util.*;

@Service
public class EventIntakeService {
    private final ObjectMapper mapper;
    private final DeliveryInbox inbox;

    public EventIntakeService(ObjectMapper mapper, DeliveryInbox inbox) {
        this.mapper =
                mapper.rebuild().enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS).build();
        this.inbox = inbox;
    }

    public void receive(String topic, String expected, String payload) {
        JsonNode node;
        try {
            node = mapper.readTree(payload);
        } catch (JacksonException invalid) {
            inbox.reject(topic, expected, payload, "INVALID_JSON");
            return;
        }
        UUID event, user, challenge = null;
        String purpose = null, key;
        Instant expires = null;
        boolean suppressed = false;
        try {
            if (node == null || !node.isObject()) throw new IllegalArgumentException();
            event = uuid(node, "eventId");
            user = uuid(node, "userId");
            if (!expected.equals(text(node, "eventType"))) throw new IllegalArgumentException();
            if (!node.path("eventVersion").isIntegralNumber()) throw new IllegalArgumentException();
            int version = node.path("eventVersion").asInt(0);
            boolean account =
                    topic.equals("transfer.events") || topic.equals("account.status.changed");
            if (account ? (version != 1 && version != 2) : version != 1)
                throw new IllegalArgumentException();
            if (!account) {
                if (!text(node, "source").equals("User Service"))
                    throw new IllegalArgumentException();
                uuid(node, "correlationId");
                Instant.parse(text(node, "occurredAt"));
            }
            if (account && version == 2) {
                Instant.parse(text(node, "occurredAt"));
                LocalDateTime.parse(text(node, "date"));
                uuid(node, "correlationId");
            }
            if (account && version == 1)
                LocalDateTime.parse(
                        text(
                                node,
                                "date")); // Explicit legacy zone is applied by the template
                                          // service.
            key = "event:" + event + ":" + user;
            switch (expected) {
                case "TRANSFER_COMPLETED" -> {
                    UUID operation = uuid(node, "operationId");
                    if (node.path("amount").decimalValue().signum() <= 0
                            || node.path("amount").decimalValue().stripTrailingZeros().scale() > 4)
                        throw new IllegalArgumentException();
                    text(node, "currency");
                    if (!text(node, "source").matches("[0-9]{20}")
                            || !text(node, "destination").matches("[0-9]{20}"))
                        throw new IllegalArgumentException();
                    key = "transfer:" + operation + ":" + user;
                }
                case "ACCOUNT_STATUS_CHANGED" -> {
                    uuid(node, "accountId");
                    text(node, "newStatus");
                    suppressed =
                            node.path("previousStatus").isMissingNode()
                                    || node.path("previousStatus").isNull();
                }
                case "USER_VERIFICATION_CODE_REQUESTED" -> {
                    challenge = uuid(node, "challengeId");
                    purpose = text(node, "purpose");
                    if (!Set.of("ACTIVATION", "DEVICE_CHANGE").contains(purpose))
                        throw new IllegalArgumentException();
                    if (!text(node, "code").matches("[0-9]{5,6}"))
                        throw new IllegalArgumentException();
                    expires = Instant.parse(text(node, "expiresAt"));
                    key = "challenge:" + challenge + ":" + purpose + ":" + user;
                }
                case "USER_ACTIVATED" ->
                        key = "activation:" + uuid(node, "activationId") + ":" + user;
                default -> throw new IllegalArgumentException();
            }
        } catch (IllegalArgumentException | java.time.DateTimeException invalid) {
            inbox.reject(topic, expected, payload, "INVALID_CONTRACT");
            return;
        }
        // Persistence failures are deliberately outside validation catches: Kafka must retry.
        inbox.accept(key, expected, topic, payload, user, challenge, purpose, expires, suppressed);
    }

    private static String text(JsonNode node, String name) {
        String value = node.path(name).asString("");
        if (!node.path(name).isTextual() || value.isBlank()) throw new IllegalArgumentException();
        return value;
    }

    private static UUID uuid(JsonNode node, String name) {
        String value = text(node, name);
        UUID id = UUID.fromString(value);
        if (!id.toString().equalsIgnoreCase(value)) throw new IllegalArgumentException();
        return id;
    }
}
