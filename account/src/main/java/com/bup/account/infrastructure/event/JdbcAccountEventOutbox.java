package com.bup.account.infrastructure.event;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import tools.jackson.databind.ObjectMapper;

/** Stores the event in Account's transaction before any Kafka publication is attempted. */
@Repository
@RequiredArgsConstructor
public class JdbcAccountEventOutbox {
    private final JdbcTemplate jdbc;
    private final ObjectMapper mapper;

    public void append(UUID eventId, String topic, String key, String type, int version,
                       UUID correlationId, LocalDateTime occurredAt, Object payload) {
        if (eventId == null || key == null || key.isBlank() || correlationId == null
                || occurredAt == null || version < 1) {
            throw new IllegalArgumentException("Event metadata is incomplete");
        }
        jdbc.update("""
                INSERT INTO account_event_outbox (id, topic, event_key, event_type,
                    event_version, correlation_id, payload, occurred_at)
                VALUES (?, ?, ?, ?, ?, ?, ?::jsonb, ?)
                """, eventId, topic, key, type, version, correlationId,
                mapper.writeValueAsString(payload), Timestamp.valueOf(occurredAt));
    }

    public List<UUID> dueIds(int limit) {
        return jdbc.query("""
                SELECT id FROM account_event_outbox
                WHERE published_at IS NULL AND next_attempt_at <= now()
                ORDER BY next_attempt_at, created_at LIMIT ?
                """, (rs, n) -> rs.getObject(1, UUID.class), limit);
    }

    public Optional<Message> claim(UUID id) {
        return jdbc.query("""
                SELECT id, topic, event_key, payload::text AS payload, attempt_count
                FROM account_event_outbox
                WHERE id = ? AND published_at IS NULL AND next_attempt_at <= now()
                FOR UPDATE SKIP LOCKED
                """, (rs, n) -> new Message(rs.getObject("id", UUID.class), rs.getString("topic"),
                rs.getString("event_key"), rs.getString("payload"), rs.getInt("attempt_count")),
                id).stream().findFirst();
    }

    public void markPublished(UUID id) {
        jdbc.update("""
                UPDATE account_event_outbox SET published_at = now(), last_error = NULL WHERE id = ?
                """, id);
    }

    public void retry(UUID id, int attempts, Instant nextAttemptAt, String error) {
        jdbc.update("""
                UPDATE account_event_outbox
                SET attempt_count = ?, next_attempt_at = ?, last_error = ? WHERE id = ?
                """, attempts, Timestamp.from(nextAttemptAt),
                error == null ? "Kafka publication failed" : error.substring(0, Math.min(error.length(), 500)), id);
    }

    public void deletePublishedBefore(Instant cutoff) {
        jdbc.update("DELETE FROM account_event_outbox WHERE published_at < ?", Timestamp.from(cutoff));
    }

    public record Message(UUID id, String topic, String key, String payload, int attemptCount) {
    }
}
