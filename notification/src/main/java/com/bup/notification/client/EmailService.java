package com.bup.notification.client;

import com.bup.notification.exception.RemoteServiceException;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.net.*;
import java.net.http.*;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.Map;

/** Existing Resend boundary, with an explicit finite HTTP transport and stable serialized body. */
@Service
public class EmailService {
    private final ObjectMapper mapper;
    private final HttpClient http;
    private final URI endpoint;
    private final String key, from;
    private final Duration timeout;

    public EmailService(
            ObjectMapper mapper,
            @Value("${resend.api-key:}") String key,
            @Value("${resend.from.email}") String from,
            @Value("${resend.url:https://api.resend.com/emails}") URI endpoint,
            @Value("${notification.http.timeout:5s}") Duration timeout) {
        this.mapper = mapper;
        this.key = key;
        this.from = from;
        this.endpoint = endpoint;
        this.timeout = timeout;
        http =
                HttpClient.newBuilder()
                        .connectTimeout(timeout)
                        .version(HttpClient.Version.HTTP_1_1)
                        .build();
    }

    public String prepareBody(String to, String subject, String html) {
        if (from.isBlank() || key.isBlank())
            throw new RemoteServiceException("RESEND_CONFIGURATION", true, Duration.ofMinutes(1));
        return mapper.writeValueAsString(
                Map.of("from", from, "to", new String[] {to}, "subject", subject, "html", html));
    }

    public String sendEmail(String to, String subject, String html) {
        return sendEmail(to, subject, html, java.util.UUID.randomUUID().toString());
    }

    public String sendEmail(String to, String subject, String html, String idempotencyKey) {
        return sendPrepared(prepareBody(to, subject, html), idempotencyKey);
    }

    public String sendPrepared(String body, String idempotencyKey) {
        if (key.isBlank())
            throw new RemoteServiceException("RESEND_CONFIGURATION", true, Duration.ofMinutes(1));
        var request =
                HttpRequest.newBuilder(endpoint)
                        .timeout(timeout)
                        .header("Authorization", "Bearer " + key)
                        .header("Idempotency-Key", idempotencyKey)
                        .header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString(body))
                        .build();
        try {
            var response = http.send(request, HttpResponse.BodyHandlers.ofString());
            int status = response.statusCode();
            if (status < 200 || status >= 300)
                throw new RemoteServiceException(
                        "RESEND_HTTP_" + status,
                        status == 429 || status >= 500 || status == 408,
                        retryAfter(response.headers().firstValue("Retry-After").orElse("")));
            String id = mapper.readTree(response.body()).path("id").asString("");
            if (id.isBlank())
                throw new RemoteServiceException("RESEND_UNCERTAIN", true, Duration.ZERO);
            return id;
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new RemoteServiceException("RESEND_INTERRUPTED", true, Duration.ZERO);
        } catch (IOException | JacksonException remote) {
            throw new RemoteServiceException("RESEND_UNCERTAIN", true, Duration.ZERO);
        }
    }

    private static Duration retryAfter(String value) {
        try {
            return Duration.ofSeconds(Math.max(0, Long.parseLong(value)));
        } catch (NumberFormatException ignored) {
            try {
                return Duration.ofSeconds(
                        Math.max(
                                0,
                                ZonedDateTime.parse(value, DateTimeFormatter.RFC_1123_DATE_TIME)
                                                .toEpochSecond()
                                        - Instant.now().getEpochSecond()));
            } catch (java.time.format.DateTimeParseException absent) {
                return Duration.ZERO;
            }
        }
    }
}
