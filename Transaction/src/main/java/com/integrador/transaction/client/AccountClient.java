package com.integrador.transaction.client;

import com.integrador.transaction.dto.*;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.net.URI;
import java.net.http.*;
import java.time.Duration;
import java.util.Map;
import java.util.UUID;
import java.util.Optional;

@Component
public class AccountClient {
    private final HttpClient http;
    private final URI transfers;
    private final URI destinations;
    private final Duration timeout;
    private final ObjectMapper mapper;

    public AccountClient(
            ObjectMapper mapper,
            @Value("${transaction.account.url}") String url,
            @Value("${transaction.account.connect-timeout}") Duration connect,
            @Value("${transaction.account.read-timeout}") Duration timeout) {
        this.mapper = mapper;
        this.transfers = URI.create(url.replaceAll("/+$", "") + "/transfers");
        this.destinations = URI.create(url.replaceAll("/+$", "") + "/products/destinations/");
        this.timeout = timeout;
        this.http =
                HttpClient.newBuilder()
                        .version(HttpClient.Version.HTTP_1_1)
                        .connectTimeout(connect)
                        .build();
    }

    public Optional<DestinationProduct> findDestination(String cip, String bearer) {
        var request = HttpRequest.newBuilder(destinations.resolve(cip))
                .timeout(timeout)
                .header("Authorization", "Bearer " + bearer)
                .GET()
                .build();
        try {
            var response = http.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() != 200) return Optional.empty();
            var destination = mapper.readValue(response.body(), DestinationProduct.class);
            if (destination == null || destination.cip() == null
                    || !destination.cip().matches("[0-9]{20}")
                    || destination.destinationAccountNumber() == null
                    || !destination.destinationAccountNumber().matches("[0-9]{16}")
                    || destination.ownerFullName() == null || destination.ownerFullName().isBlank()) {
                return Optional.empty();
            }
            return Optional.of(destination);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            return Optional.empty();
        } catch (IOException | JacksonException unavailable) {
            return Optional.empty();
        }
    }

    public ExecutionResult execute(TransferView transfer, String bearer) {
        String body =
                mapper.writeValueAsString(
                        Map.of(
                                "productAccountNumber",
                                transfer.productAccountNumber(),
                                "destinationAccountNumber",
                                transfer.destinationAccountNumber(),
                                "destinationCip",
                                transfer.destinationCip(),
                                "amount",
                                transfer.amount()));
        var request =
                HttpRequest.newBuilder(transfers)
                        .timeout(timeout)
                        .header("Authorization", "Bearer " + bearer)
                        .header("Idempotency-Key", transfer.transferId().toString())
                        .header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString(body))
                        .build();
        try {
            var response = http.send(request, HttpResponse.BodyHandlers.ofString());
            int status = response.statusCode();
            if (status == 401 || status == 403) return ExecutionResult.NotExecuted.INSTANCE;
            if (status == 200) {
                String id = mapper.readTree(response.body()).path("operationId").asString("");
                UUID operation = UUID.fromString(id);
                if (operation.toString().equalsIgnoreCase(id))
                    return new ExecutionResult.Confirmed(operation);
            }
            if (status == 400 || status == 409) {
                String code = mapper.readTree(response.body()).path("code").asString("");
                if ((status == 400
                                && ("INVALID_AMOUNT".equals(code)
                                        || "INVALID_ACCOUNT".equals(code)))
                        || (status == 409
                                && ("INSUFFICIENT_FUNDS".equals(code)
                                        || "ACCOUNT_BLOCKED".equals(code)))) {
                    return new ExecutionResult.Declined(TransferErrorCode.valueOf(code));
                }
            }
        } catch (java.net.ConnectException | HttpConnectTimeoutException unavailable) {
            return ExecutionResult.NotExecuted.INSTANCE;
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        } catch (IOException | JacksonException | IllegalArgumentException uncertain) {
            // No confirmed financial result is available.
        }
        return ExecutionResult.Unknown.INSTANCE;
    }
}
