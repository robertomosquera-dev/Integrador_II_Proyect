package com.bup.notification.provider;

import tools.jackson.databind.ObjectMapper;

import java.time.*;
import java.util.*;

public final class EventTestData {
    private EventTestData() {}

    public static Map<String, Object> transfer(UUID user, UUID operation) {
        var event = new HashMap<String, Object>();
        event.put("eventId", UUID.randomUUID().toString());
        event.put("eventType", "TRANSFER_COMPLETED");
        event.put("eventVersion", 2);
        event.put("userId", user.toString());
        event.put("operationId", operation.toString());
        event.put("correlationId", operation.toString());
        event.put("occurredAt", Instant.now().toString());
        event.put("date", LocalDateTime.now().toString());
        event.put("source", "1".repeat(20));
        event.put("destination", "2".repeat(20));
        event.put("amount", new java.math.BigDecimal("0.0001"));
        event.put("currency", "PEN");
        return event;
    }

    public static String json(Map<String, Object> event) {
        return new ObjectMapper().writeValueAsString(event);
    }
}
