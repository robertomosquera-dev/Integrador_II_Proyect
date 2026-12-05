package com.bup.notification.listener;

import com.bup.notification.dto.PersonalNotification.Type;
import com.bup.notification.service.PersonalInbox;
import java.time.Instant;
import java.util.Set;
import java.util.UUID;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/** Independent consumer group. This listener has no email dispatch dependency. */
@Component
public class PersonalInboxListener {
    private static final String GROUP = "${NOTIFICATION_APP_GROUP:notification-app-inbox}";
    private static final Set<String> ACCOUNT_STATES = Set.of("ACTIVE", "INACTIVE", "SUSPENDED", "CLOSED");
    private final ObjectMapper json;
    private final PersonalInbox inbox;

    public PersonalInboxListener(ObjectMapper json, PersonalInbox inbox) {
        this.json = json;
        this.inbox = inbox;
    }

    @KafkaListener(topics = "account.movements.created", groupId = GROUP)
    public void movement(String payload) {
        Notice notice;
        try {
            var event = object(payload, "PRODUCT_MOVEMENT_CREATED", 1);
            UUID owner = id(event, "ownerUserId");
            UUID operation = id(event, "operationId");
            UUID product = id(event, "productId");
            UUID movement = id(event, "movementId");
            String direction = event.path("direction").asString();
            if (!Set.of("DEBIT", "CREDIT").contains(direction)) return;
            String amount = event.path("amount").asString("");
            if (!event.path("amount").isTextual() || !amount.matches("[0-9]{1,15}(\\.[0-9]{1,4})?")
                    || new java.math.BigDecimal(amount).signum() <= 0 || !"PEN".equals(event.path("currency").asString())) return;
            Instant.parse(event.path("occurredAt").asString());
            boolean credit = "CREDIT".equals(direction);
            notice = new Notice(owner, "movement:" + movement + ":" + owner,
                    credit ? Type.MOVEMENT_CREDITED : Type.MOVEMENT_DEBITED,
                    credit ? "Movimiento recibido" : "Movimiento enviado",
                    "Se confirmó " + (credit ? "un abono" : "un cargo") + " de PEN " + amount + " en tu producto.",
                    operation, product);
        } catch (JacksonException | IllegalArgumentException | java.time.DateTimeException invalid) {
            return;
        }
        persist(notice);
    }

    @KafkaListener(topics = "user.lifecycle.events", groupId = GROUP)
    public void welcome(String payload) {
        Notice notice;
        try {
            var event = object(payload, "USER_ACTIVATED", 1);
            if (!"User Service".equals(event.path("source").asString())) return;
            Instant.parse(event.path("occurredAt").asString());
            UUID owner = id(event, "userId");
            UUID activation = id(event, "activationId");
            notice = new Notice(owner, "welcome:" + activation + ":" + owner, Type.WELCOME,
                    "Te damos la bienvenida", "Tu usuario ya está activo.", null, null);
        } catch (JacksonException | IllegalArgumentException | java.time.DateTimeException invalid) {
            return;
        }
        persist(notice);
    }

    @KafkaListener(topics = "account.status.changed", groupId = GROUP)
    public void accountStatus(String payload) {
        Notice notice;
        try {
            var event = object(payload, "ACCOUNT_STATUS_CHANGED", 1, 2);
            id(event, "accountId");
            String before = event.path("previousStatus").asString("");
            String after = event.path("newStatus").asString("");
            if (!ACCOUNT_STATES.contains(before) || !ACCOUNT_STATES.contains(after) || before.equals(after)) return;
            UUID owner = id(event, "userId");
            notice = new Notice(owner, "account-status:" + id(event, "eventId") + ":" + owner,
                    Type.ACCOUNT_STATUS_CHANGED, "Estado de cuenta actualizado",
                    "Tu cuenta pasó de " + before + " a " + after + ".", null, null);
        } catch (JacksonException | IllegalArgumentException invalid) {
            return;
        }
        persist(notice);
    }

    private JsonNode object(String payload, String type, int... versions) {
        var event = json.readTree(payload);
        if (event == null || !event.isObject() || !type.equals(event.path("eventType").asString())
                || !event.path("eventVersion").isIntegralNumber()
                || java.util.Arrays.stream(versions).noneMatch(version -> version == event.path("eventVersion").asInt()))
            throw new IllegalArgumentException();
        id(event, "eventId");
        return event;
    }

    private UUID id(JsonNode node, String key) {
        String value = node.path(key).asString("");
        UUID uuid = UUID.fromString(value);
        if (!uuid.toString().equalsIgnoreCase(value)) throw new IllegalArgumentException();
        return uuid;
    }

    private void persist(Notice notice) {
        inbox.receive(notice.owner(), notice.key(), notice.type(), notice.title(), notice.message(),
                notice.operation(), notice.product());
    }

    private record Notice(UUID owner, String key, Type type, String title, String message, UUID operation, UUID product) {}
}
