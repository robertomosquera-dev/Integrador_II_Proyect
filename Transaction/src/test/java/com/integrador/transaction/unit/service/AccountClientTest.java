package com.integrador.transaction.unit.service;

import static com.integrador.transaction.provider.TransferTestData.input;

import static org.junit.jupiter.api.Assertions.assertSame;

import com.integrador.transaction.dto.*;
import com.integrador.transaction.client.AccountClient;
import com.sun.net.httpserver.HttpServer;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import tools.jackson.databind.ObjectMapper;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

class AccountClientTest {
    @ParameterizedTest
    @CsvSource({
        "200,''",
        "200,invalid-json",
        "200,{\"operationId\":\"invalid\"}",
        "409,{\"code\":\"DUPLICATE_TRANSFER\"}",
        "500,{\"code\":\"INSUFFICIENT_FUNDS\"}"
    })
    void unconfirmedReplyKeepsRequestPending(int status, String body) throws Exception {
        var account = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        account.createContext(
                "/transfers",
                exchange -> {
                    try (exchange) {
                        exchange.getRequestBody().readAllBytes();
                        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
                        exchange.sendResponseHeaders(status, bytes.length);
                        exchange.getResponseBody().write(bytes);
                    }
                });
        account.start();
        try {
            var input = input("10", "Lunch");
            var view =
                    new TransferView(
                            UUID.randomUUID(),
                            TransferStatus.PENDING,
                            input.productAccountNumber(),
                            input.destinationCip(),
                            input.destinationAccountNumber(),
                            input.amount(),
                            input.currency(),
                            input.description(),
                            null,
                            null,
                            Instant.EPOCH,
                            Instant.EPOCH,
                            null);
            var client =
                    new AccountClient(
                            new ObjectMapper(),
                            "http://127.0.0.1:" + account.getAddress().getPort(),
                            Duration.ofSeconds(2),
                            Duration.ofSeconds(2));
            assertSame(ExecutionResult.Unknown.INSTANCE, client.execute(view, "test"));
        } finally {
            account.stop(0);
        }
    }
}
