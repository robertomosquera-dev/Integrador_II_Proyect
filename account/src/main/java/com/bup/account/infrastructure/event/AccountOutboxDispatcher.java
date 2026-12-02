package com.bup.account.infrastructure.event;

import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.ThreadLocalRandom;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
@RequiredArgsConstructor
@Slf4j
public class AccountOutboxDispatcher {
    private final JdbcAccountEventOutbox outbox;
    private final KafkaTemplate<String, String> kafka;

    @Transactional
    public void deliver(UUID id) {
        var claimed = outbox.claim(id);
        if (claimed.isEmpty()) return;
        var message = claimed.get();
        try {
            kafka.send(message.topic(), message.key(), message.payload()).get(10, TimeUnit.SECONDS);
            outbox.markPublished(id);
        } catch (Exception failure) {
            if (failure instanceof InterruptedException) Thread.currentThread().interrupt();
            int attempts = message.attemptCount() + 1;
            long delay = Math.min(300, 1L << Math.min(attempts, 8))
                    + ThreadLocalRandom.current().nextLong(3);
            outbox.retry(id, attempts, Instant.now().plusSeconds(delay), failure.getMessage());
            log.warn("No se pudo publicar el evento {} en {}; intento {}", id, message.topic(), attempts, failure);
        }
    }
}
