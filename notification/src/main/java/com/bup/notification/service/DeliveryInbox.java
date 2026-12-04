package com.bup.notification.service;

import com.bup.notification.repository.DeliveryRepository;

import lombok.RequiredArgsConstructor;

import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.*;
import java.time.Instant;
import java.util.HexFormat;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class DeliveryInbox {
    private final DeliveryRepository repository;

    public void accept(
            String key,
            String type,
            String topic,
            String payload,
            UUID user,
            UUID challenge,
            String purpose,
            Instant expires,
            boolean suppressed) {
        repository.insert(
                key,
                type,
                topic,
                suppressed ? null : payload,
                user,
                challenge,
                purpose,
                expires,
                suppressed ? "SUPPRESSED" : "PENDING");
    }

    public void reject(String topic, String type, String payload, String reason) {
        try {
            String key =
                    HexFormat.of()
                            .formatHex(
                                    MessageDigest.getInstance("SHA-256")
                                            .digest(
                                                    (topic + ":" + payload)
                                                            .getBytes(StandardCharsets.UTF_8)));
            repository.diagnose("invalid:" + key, type, topic, reason);
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }
}
