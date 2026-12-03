package com.integrador.transaction.unit.service;

import com.integrador.transaction.client.AccountClient;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.ObjectMapper;
import java.net.InetSocketAddress;
import java.time.Duration;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import static org.junit.jupiter.api.Assertions.*;

class AccountDestinationTest {
    @ParameterizedTest
    @ValueSource(strings = {"ok", "missing", "unavailable", "timeout", "malformed"})
    void readsRealDestinationContractAndBoundsCommunication(String mode) throws Exception {
        var calls = new AtomicInteger();
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            server.setExecutor(executor);
            server.createContext("/products/destinations/33333333333333333333", exchange -> {
                try (exchange) {
                    calls.incrementAndGet();
                    assertEquals("GET", exchange.getRequestMethod());
                    assertEquals("Bearer token", exchange.getRequestHeaders().getFirst("Authorization"));
                    if (mode.equals("timeout")) {
                        try { Thread.sleep(400); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
                    }
                    var body = (mode.equals("malformed") ? "invalid-json" :
                            "{\"cip\":\"33333333333333333333\",\"destinationAccountNumber\":\"2222222222222222\",\"ownerFullName\":\"Sergio Pérez\"}").getBytes(java.nio.charset.StandardCharsets.UTF_8);
                    int status = mode.equals("missing") ? 404 : mode.equals("unavailable") ? 409 : 200;
                    exchange.sendResponseHeaders(status, body.length);
                    exchange.getResponseBody().write(body);
                } catch (java.io.IOException disconnected) { /* expected after client timeout */ }
            });
            server.start();
            try {
                var client = new AccountClient(new ObjectMapper(), "http://127.0.0.1:" + server.getAddress().getPort(),
                        Duration.ofSeconds(1), Duration.ofMillis(150));
                var result = client.findDestination("33333333333333333333", "token");
                assertEquals(mode.equals("ok"), result.isPresent());
                if (result.isPresent()) assertEquals("Sergio Pérez", result.get().ownerFullName());
                assertEquals(1, calls.get());
            } finally { server.stop(0); }
        }
    }
}
