package com.bup.notification.integration;

import static org.junit.jupiter.api.Assertions.*;

import com.bup.notification.config.*;
import com.bup.notification.provider.EventTestData;
import com.bup.notification.service.*;
import com.sun.net.httpserver.HttpServer;

import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.*;

import java.net.*;
import java.nio.charset.StandardCharsets;
import java.time.*;
import java.util.*;

@DatabaseIntegrationTest
class ResendBoundaryIT {
    static HttpServer server;
    static volatile int response = 200;
    static final List<String> keys = new ArrayList<>(), bodies = new ArrayList<>();
    @Autowired JdbcTemplate jdbc;
    @Autowired EventIntakeService intake;
    @Autowired DeliveryTransactionService transactions;
    @Autowired DeliveryDispatcher dispatcher;

    @DynamicPropertySource
    static void http(DynamicPropertyRegistry p) throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext(
                "/emails",
                exchange -> {
                    try (exchange) {
                        keys.add(exchange.getRequestHeaders().getFirst("Idempotency-Key"));
                        bodies.add(
                                new String(
                                        exchange.getRequestBody().readAllBytes(),
                                        StandardCharsets.UTF_8));
                        exchange.getResponseHeaders().set("Retry-After", "3");
                        byte[] body =
                                "{\"id\":\"provider-accepted\"}".getBytes(StandardCharsets.UTF_8);
                        exchange.sendResponseHeaders(response, body.length);
                        exchange.getResponseBody().write(body);
                    }
                });
        server.start();
        p.add("notification.user.url", () -> "http://127.0.0.1:1");
        p.add("resend.url", () -> "http://127.0.0.1:" + server.getAddress().getPort() + "/emails");
    }

    @AfterAll
    static void close() {
        server.stop(0);
    }

    @BeforeEach
    void clean() {
        DatabaseCleanup.clear(jdbc);
        keys.clear();
        bodies.clear();
        response = 200;
    }

    void prepared() {
        intake.receive(
                "transfer.events",
                "TRANSFER_COMPLETED",
                EventTestData.json(EventTestData.transfer(UUID.randomUUID(), UUID.randomUUID())));
        var row = transactions.reserve(Duration.ofSeconds(60)).orElseThrow();
        transactions.freeze(
                row,
                "owner@example.test",
                "Subject",
                "<p>Stable body</p>",
                "{\"to\":[\"owner@example.test\"],\"subject\":\"Subject\",\"html\":\"Stable"
                    + " body\",\"from\":\"sender@example.test\"}");
        transactions.finish(row, "PENDING", null, null, Duration.ZERO);
    }

    @Test
    void retryAfterAndFrozenPayloadAreRespected() {
        prepared();
        response = 429;
        dispatcher.dispatch();
        assertEquals(
                "PENDING",
                jdbc.queryForObject("select status from notification_delivery", String.class));
        assertEquals(1, keys.size());
        dispatcher.dispatch();
        assertEquals(1, keys.size());
        jdbc.update("update notification_delivery set next_attempt_at=now()");
        response = 200;
        dispatcher.dispatch();
        assertEquals(2, keys.size());
        assertEquals(keys.get(0), keys.get(1));
        assertEquals(bodies.get(0), bodies.get(1));
        assertEquals(
                "SENT",
                jdbc.queryForObject("select status from notification_delivery", String.class));
    }

    @Test
    void localFailureAfterAcceptanceIsNotAProviderFailure() {
        prepared();
        jdbc.execute(
                "alter table notification_delivery add constraint fail_sent check(status<>'SENT')"
                    + " NOT VALID");
        try {
            assertThrows(org.springframework.dao.DataAccessException.class, dispatcher::dispatch);
        } finally {
            jdbc.execute("alter table notification_delivery drop constraint fail_sent");
        }
        assertEquals(
                "PROCESSING",
                jdbc.queryForObject("select status from notification_delivery", String.class));
        jdbc.update("update notification_delivery set lease_until=now()-interval '1 second'");
        dispatcher.dispatch();
        assertEquals(2, keys.size());
        assertEquals(keys.get(0), keys.get(1));
        assertEquals(bodies.get(0), bodies.get(1));
    }

    @Test
    void permanentErrorIsDeadWithoutRetry() {
        prepared();
        response = 400;
        dispatcher.dispatch();
        assertEquals(
                "DEAD",
                jdbc.queryForObject("select status from notification_delivery", String.class));
        dispatcher.dispatch();
        assertEquals(1, keys.size());
    }

    @Test
    void expiredCodeIsPurgedWithoutUserLookupOrProviderCall() {
        var event = new HashMap<String, Object>();
        UUID id = UUID.randomUUID();
        event.put("eventId", id.toString());
        event.put("eventType", "USER_VERIFICATION_CODE_REQUESTED");
        event.put("eventVersion", 1);
        event.put("source", "User Service");
        event.put("correlationId", id.toString());
        event.put("userId", UUID.randomUUID().toString());
        event.put("occurredAt", Instant.now().minusSeconds(400).toString());
        event.put("challengeId", UUID.randomUUID().toString());
        event.put("purpose", "ACTIVATION");
        event.put(
                "code",
                String.format(
                        "%05d", java.util.concurrent.ThreadLocalRandom.current().nextInt(100000)));
        event.put("expiresAt", Instant.now().minusSeconds(1).toString());
        intake.receive(
                "user.verification.requested",
                "USER_VERIFICATION_CODE_REQUESTED",
                EventTestData.json(event));
        dispatcher.dispatch();
        assertEquals(
                "SUPPRESSED",
                jdbc.queryForObject("select status from notification_delivery", String.class));
        assertNull(
                jdbc.queryForObject(
                        "select source_payload::text from notification_delivery", String.class));
        assertTrue(keys.isEmpty());
    }
}
