package com.bup.notification.service;

import com.bup.notification.client.*;
import com.bup.notification.dto.*;
import com.bup.notification.exception.RemoteServiceException;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.*;

@Service
public class DeliveryDispatcher {
    private final DeliveryTransactionService transactions;
    private final UserRecipientClient users;
    private final NotificationService templates;
    private final EmailService email;
    private final int maxAttempts;
    private final Duration lease;

    public DeliveryDispatcher(
            DeliveryTransactionService transactions,
            UserRecipientClient users,
            NotificationService templates,
            EmailService email,
            @Value("${notification.delivery.max-attempts:10}") int maxAttempts,
            @Value("${notification.delivery.lease:60s}") Duration lease) {
        this.transactions = transactions;
        this.users = users;
        this.templates = templates;
        this.email = email;
        this.maxAttempts = maxAttempts;
        this.lease = lease;
    }

    @Scheduled(
            fixedDelayString = "${notification.delivery.poll-ms:2000}",
            initialDelayString = "${notification.delivery.poll-ms:2000}")
    public void dispatch() {
        for (int i = 0; i < 20; i++) {
            var reserved = transactions.reserve(lease);
            if (reserved.isEmpty()) return;
            var row = reserved.get();
            if (row.expiresAt() != null && !row.expiresAt().isAfter(Instant.now())) {
                complete(row, "SUPPRESSED", null, "EXPIRED", Duration.ZERO);
                continue;
            }
            String body = row.providerPayload();
            try {
                if (body == null || row.purpose() != null) {
                    var canonical = users.resolve(row);
                    if (canonical.isEmpty()
                            || !canonical.get().valid()
                            || (row.recipient() != null
                                    && !row.recipient().equals(canonical.get().email()))) {
                        complete(
                                row,
                                "SUPPRESSED",
                                null,
                                "RECIPIENT_OR_GENERATION_UNAVAILABLE",
                                Duration.ZERO);
                        continue;
                    }
                    if (body == null) {
                        var prepared = templates.prepareEvent(row.payload(), canonical.get());
                        body =
                                email.prepareBody(
                                        prepared.recipient(), prepared.subject(), prepared.html());
                        if (!transactions.freeze(
                                row,
                                prepared.recipient(),
                                prepared.subject(),
                                prepared.html(),
                                body)) continue;
                    }
                }
                // Network operations execute outside all database transactions.
                if (row.expiresAt() != null && !row.expiresAt().isAfter(Instant.now())) {
                    complete(row, "SUPPRESSED", null, "EXPIRED", Duration.ZERO);
                    continue;
                }
                String provider = email.sendPrepared(body, row.id().toString());
                complete(row, "SENT", provider, null, Duration.ZERO);
            } catch (RemoteServiceException remote) {
                Duration delay =
                        Duration.ofSeconds(Math.min(3600, 1L << Math.min(row.attempts(), 12)));
                if (remote.retryAfter().compareTo(delay) > 0) delay = remote.retryAfter();
                // User unavailability does not turn a still-valid code into an assumed valid send.
                boolean pending =
                        remote.retryable()
                                && ((row.purpose() != null
                                                && remote.getMessage().equals("USER_UNAVAILABLE"))
                                        || row.attempts() < maxAttempts);
                complete(row, pending ? "PENDING" : "DEAD", null, remote.getMessage(), delay);
            }
        }
    }

    private void complete(
            QueuedDelivery row, String status, String provider, String error, Duration delay) {
        if (!transactions.finish(row, status, provider, error, delay))
            org.slf4j.LoggerFactory.getLogger("notification.delivery")
                    .warn(
                            "Late result ignored deliveryId={} attemptId={} providerId={}",
                            row.id(),
                            row.leaseId(),
                            provider);
    }

    @Scheduled(fixedDelay = 60000, initialDelay = 60000)
    public void purge() {
        transactions.purge();
    }
}
