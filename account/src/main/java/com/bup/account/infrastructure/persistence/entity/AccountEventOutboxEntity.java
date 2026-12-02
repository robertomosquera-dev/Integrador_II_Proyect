package com.bup.account.infrastructure.persistence.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.UUID;

/** JPA mapping also keeps schema generation in existing integration tests aligned with Flyway. */
@Entity
@Table(name = "account_event_outbox")
public class AccountEventOutboxEntity {
    @Id private UUID id;
    @Column(nullable = false, length = 80) private String topic;
    @Column(name = "event_key", nullable = false, length = 255) private String eventKey;
    @Column(name = "event_type", nullable = false, length = 80) private String eventType;
    @Column(name = "event_version", nullable = false) private int eventVersion;
    @Column(name = "correlation_id", nullable = false) private UUID correlationId;
    @Column(nullable = false, columnDefinition = "jsonb") private String payload;
    @Column(name = "occurred_at", nullable = false) private LocalDateTime occurredAt;
    @Column(name = "created_at", nullable = false) private Instant createdAt;
    @Column(name = "attempt_count", nullable = false) private int attemptCount;
    @Column(name = "next_attempt_at", nullable = false) private Instant nextAttemptAt;
    @Column(name = "last_error", length = 500) private String lastError;
    @Column(name = "published_at") private Instant publishedAt;
}
