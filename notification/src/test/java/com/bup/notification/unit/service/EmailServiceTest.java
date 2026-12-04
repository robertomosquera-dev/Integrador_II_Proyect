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
    @org.junit.jupiter.api.Test
    void notificationReadsEnvironmentAndProviderErrorsDoNotExposeSecrets() throws Exception {
        String secret = "private-test-sentinel";
        var captured = new ArrayList<String>();
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/emails", exchange -> {
            try (exchange) {
                captured.add(exchange.getRequestHeaders().getFirst("Authorization"));
                captured.add(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
                byte[] response = ("provider echoed " + secret + " temporary-sensitive-content").getBytes(StandardCharsets.UTF_8);
                exchange.sendResponseHeaders(400, response.length);
                exchange.getResponseBody().write(response);
            }
        });
        server.start();
        try (var context = new org.springframework.context.annotation.AnnotationConfigApplicationContext()) {
            var properties = new HashMap<String, Object>();
            properties.put("RESEND_API_KEY", secret);
            properties.put("RESEND_FROM_EMAIL", "LlamaBank <notificaciones@rbcode.xyz>");
            properties.put("RESEND_URL", "http://127.0.0.1:" + server.getAddress().getPort() + "/emails");
            context.getEnvironment().getPropertySources().addFirst(
                new org.springframework.core.env.SystemEnvironmentPropertySource("notification-env-test", properties));
            context.getBeanFactory().setConversionService(org.springframework.boot.convert.ApplicationConversionService.getSharedInstance());
            context.registerBean(ObjectMapper.class, () -> new ObjectMapper());
            context.register(EmailService.class);
            context.refresh();
            var error = assertThrows(RemoteServiceException.class, () -> context.getBean(EmailService.class)
                .sendEmail("recipient@example.test", "Technical", "<p>Test</p>", "stable-key"));
            assertEquals("RESEND_HTTP_400", error.getMessage());
            assertFalse(error.toString().contains(secret));
            assertFalse(error.toString().contains("temporary-sensitive-content"));
            assertNull(error.getCause());
            assertTrue(captured.get(0).equals("Bearer " + secret), "Configured credential reaches only the simulated provider");
            assertTrue(captured.get(1).contains("LlamaBank <notificaciones@rbcode.xyz>"));
        } finally { server.stop(0); }
    }

}
