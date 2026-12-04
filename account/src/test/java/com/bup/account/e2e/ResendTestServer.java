package com.bup.account.e2e;

import com.sun.net.httpserver.HttpServer;

import tools.jackson.databind.*;

import java.net.*;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/** Only the external Resend frontier is simulated. Never logs message bodies or temporary codes. */
final class ResendTestServer implements AutoCloseable {
    private final HttpServer server;
    private final ObjectMapper json = new ObjectMapper();
    private final Map<String, JsonNode> accepted = new ConcurrentHashMap<>();

    ResendTestServer() throws Exception {
        this("127.0.0.1");
    }

    ResendTestServer(String address) throws Exception {
        server = HttpServer.create(new InetSocketAddress(address, 0), 0);
        server.createContext(
                "/emails",
                exchange -> {
                    try (exchange) {
                        String key = exchange.getRequestHeaders().getFirst("Idempotency-Key");
                        JsonNode body = json.readTree(exchange.getRequestBody());
                        int status = key == null ? 400 : 200;
                        if (key != null) {
                            var old = accepted.putIfAbsent(key, body);
                            if (old != null && !old.equals(body)) status = 409;
                        }
                        byte[] result =
                                json.writeValueAsString(
                                                Map.of(
                                                        "id",
                                                        key == null
                                                                ? "invalid"
                                                                : "accepted-" + key))
                                        .getBytes(StandardCharsets.UTF_8);
                        exchange.getResponseHeaders().set("Content-Type", "application/json");
                        exchange.sendResponseHeaders(status, result.length);
                        exchange.getResponseBody().write(result);
                    }
                });
        server.start();
    }

    String url() {
        return "http://" + server.getAddress().getAddress().getHostAddress() + ":" + server.getAddress().getPort() + "/emails";
    }

    List<JsonNode> matching(String recipient, String subject) {
        return accepted.values().stream()
                .filter(
                        n ->
                                n.path("to").get(0).asString().equals(recipient)
                                        && n.path("subject").asString().equals(subject))
                .toList();
    }

    JsonNode await(String recipient, String subject, int count) throws Exception {
        long until = System.nanoTime() + Duration.ofSeconds(45).toNanos();
        while (System.nanoTime() < until) {
            var messages = matching(recipient, subject);
            if (messages.size() == count) return messages.getLast();
            Thread.sleep(100);
        }
        throw new AssertionError(
                "Expected provider acceptance count was not reached (no message content logged)");
    }

    @Override
    public void close() {
        server.stop(0);
    }
}
