package com.bup.notification.unit.service;

import static org.junit.jupiter.api.Assertions.*;

import com.bup.notification.client.EmailService;
import com.bup.notification.exception.RemoteServiceException;
import com.sun.net.httpserver.HttpServer;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import tools.jackson.databind.ObjectMapper;

import java.net.*;
import java.nio.charset.StandardCharsets;
import java.time.*;
import java.util.*;

class EmailServiceTest {
    @ParameterizedTest
    @ValueSource(ints = {200, 429, 500, 400})
    void resendHttpContractIsStableAndClassifiesErrors(int status) throws Exception {
        var requests = new ArrayList<String>();
        var keys = new ArrayList<String>();
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext(
                "/emails",
                exchange -> {
                    try (exchange) {
                        requests.add(
                                new String(
                                        exchange.getRequestBody().readAllBytes(),
                                        StandardCharsets.UTF_8));
                        keys.add(exchange.getRequestHeaders().getFirst("Idempotency-Key"));
                        exchange.getResponseHeaders().set("Retry-After", "7");
                        byte[] body = "{\"id\":\"provider-id\"}".getBytes(StandardCharsets.UTF_8);
                        exchange.sendResponseHeaders(status, body.length);
                        exchange.getResponseBody().write(body);
                    }
                });
        server.start();
        try {
            var client =
                    new EmailService(
                            new ObjectMapper(),
                            "test-only",
                            "sender@example.test",
                            URI.create(
                                    "http://127.0.0.1:"
                                            + server.getAddress().getPort()
                                            + "/emails"),
                            Duration.ofSeconds(1));
            String body = client.prepareBody("recipient@example.test", "Subject", "<p>Body</p>");
            for (int i = 0; i < 2; i++)
                if (status == 200)
                    assertEquals("provider-id", client.sendPrepared(body, "stable-key"));
                else {
                    var error =
                            assertThrows(
                                    RemoteServiceException.class,
                                    () -> client.sendPrepared(body, "stable-key"));
                    assertEquals(status == 429 || status == 500, error.retryable());
                    assertEquals(Duration.ofSeconds(7), error.retryAfter());
                }
            assertEquals(List.of("stable-key", "stable-key"), keys);
            assertEquals(requests.get(0), requests.get(1));
            assertTrue(requests.get(0).contains("recipient@example.test"));
        } finally {
            server.stop(0);
        }
    }

    @org.junit.jupiter.api.Test
    void timeoutIsFiniteAndRetryable() throws Exception {
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext(
                "/emails",
                exchange -> {
                    try (exchange) {
                        try {
                            Thread.sleep(700);
                        } catch (InterruptedException interrupted) {
                            Thread.currentThread().interrupt();
                        }
                    }
                });
        server.start();
        try {
            var client =
                    new EmailService(
                            new ObjectMapper(),
                            "test-only",
                            "sender@example.test",
                            URI.create(
                                    "http://127.0.0.1:"
                                            + server.getAddress().getPort()
                                            + "/emails"),
                            Duration.ofMillis(100));
            long started = System.nanoTime();
            var error =
                    assertThrows(
                            RemoteServiceException.class,
                            () -> client.sendPrepared("{}", "stable-key"));
            assertTrue(error.retryable());
            assertTrue(System.nanoTime() - started < Duration.ofSeconds(3).toNanos());
        } finally {
            server.stop(0);
        }
    }
}
