package com.bup.notification.client;

import com.bup.notification.dto.*;
import com.bup.notification.exception.RemoteServiceException;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.net.*;
import java.net.http.*;
import java.time.Duration;
import java.util.*;

@Component
public class UserRecipientClient {
    private final HttpClient http;
    private final String base, token;
    private final Duration timeout;
    private final ObjectMapper mapper;

    public UserRecipientClient(
            ObjectMapper mapper,
            @Value("${notification.user.url:http://localhost:8000}") String base,
            @Value("${notification.internal-token:}") String token,
            @Value("${notification.http.timeout:5s}") Duration timeout) {
        this.mapper = mapper;
        this.base = base.replaceAll("/+$", "");
        this.token = token;
        this.timeout = timeout;
        this.http = HttpClient.newBuilder().connectTimeout(timeout).build();
    }

    public Optional<Recipient> resolve(QueuedDelivery row) {
        String path = base + "/internal/notifications/recipients/" + row.userId();
        if (row.purpose() != null)
            path += "?purpose=" + row.purpose() + "&challenge_id=" + row.challengeId();
        var request =
                HttpRequest.newBuilder(URI.create(path))
                        .timeout(timeout)
                        .header("X-Notification-Token", token)
                        .GET()
                        .build();
        try {
            var response = http.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() == 404) return Optional.empty();
            if (response.statusCode() != 200) throw unavailable();
            var result = mapper.readValue(response.body(), Recipient.class);
            if (result == null
                    || !row.userId().equals(result.userId())
                    || result.email() == null
                    || !result.email().contains("@")) throw unavailable();
            return Optional.of(result);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw unavailable();
        } catch (IOException | JacksonException remote) {
            throw unavailable();
        }
    }

    private RemoteServiceException unavailable() {
        return new RemoteServiceException("USER_UNAVAILABLE", true, Duration.ZERO);
    }
}
