package com.integrador.transaction.persistence;

import com.integrador.transaction.application.*;

import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;

import lombok.RequiredArgsConstructor;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import tools.jackson.databind.ObjectMapper;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Map;
import java.util.UUID;

@Repository
@RequiredArgsConstructor
public class TransferStore {
    private final JdbcTemplate jdbc;
    private final EntityManager entities;
    private final ObjectMapper mapper;

    public record Reservation(TransferView view, boolean created) {}

    @Transactional
    public Reservation reserve(UUID owner, String key, TransferInput input) {
        UUID id = UUID.randomUUID();
        int inserted =
                jdbc.update(
                        """
                        INSERT INTO transfer_request
                          (id,user_id,idempotency_key,product_account_number,destination_cip,destination_account_number,
                           amount,currency,description,status,created_at,updated_at)
                        VALUES (?,?,?,?,?,?,?,?,?,'PENDING',now(),now())
                        ON CONFLICT (user_id,idempotency_key) DO NOTHING
                        """,
                        id,
                        owner,
                        key,
                        input.productAccountNumber(),
                        input.destinationCip(),
                        input.destinationAccountNumber(),
                        input.amount(),
                        input.currency(),
                        input.description());
        var row =
                entities.createQuery(
                                """
                                from TransferRequestEntity where userId = :owner and idempotencyKey = :key
                                """,
                                TransferRequestEntity.class)
                        .setParameter("owner", owner)
                        .setParameter("key", key)
                        .getSingleResult();
        var view = TransferView.from(row);
        if (!view.input().sameContent(input)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Idempotency key conflict");
        }
        if (inserted == 1) append(row, "TransferRequestRegistered");
        return new Reservation(view, inserted == 1);
    }

    @Transactional(readOnly = true)
    public TransferView get(UUID owner, UUID id) {
        return TransferView.from(owned(owner, id, LockModeType.NONE));
    }

    @Transactional
    public TransferView beginRetry(UUID owner, UUID id) {
        var row = owned(owner, id, LockModeType.PESSIMISTIC_WRITE);
        if (row.getStatus() == TransferStatus.PENDING) {
            row.setUnresolvedAttempts(row.getUnresolvedAttempts() + 1);
        }
        return TransferView.from(row);
    }

    @Transactional
    public TransferView finish(UUID owner, UUID id, ExecutionResult result) {
        var row = owned(owner, id, LockModeType.PESSIMISTIC_WRITE);
        if (row.getStatus() != TransferStatus.PENDING) return TransferView.from(row);
        Instant now = Instant.now().truncatedTo(ChronoUnit.MICROS);
        if (result instanceof ExecutionResult.Confirmed confirmed) {
            row.setStatus(TransferStatus.COMPLETED);
            row.setAccountOperationId(confirmed.operationId());
            row.setCompletedAt(now);
            row.setUnresolvedAttempts(0);
            row.setRecoveryRequired(false);
            row.setUpdatedAt(now);
            append(row, "TransferRequestCompleted");
        } else {
            // A refusal for this HTTP call cannot resolve a different call whose reply was lost.
            if (result != ExecutionResult.Unknown.INSTANCE) {
                row.setUnresolvedAttempts(row.getUnresolvedAttempts() - 1);
            }
            if (result instanceof ExecutionResult.Declined declined
                    && row.getUnresolvedAttempts() == 0) {
                row.setStatus(TransferStatus.REJECTED);
                row.setRecoveryRequired(false);
                row.setRejectionCode(declined.code());
                row.setUpdatedAt(now);
                append(row, "TransferRequestRejected");
            } else {
                row.setRecoveryRequired(true);
            }
        }
        return TransferView.from(row);
    }

    private TransferRequestEntity owned(UUID owner, UUID id, LockModeType lock) {
        return entities
                .createQuery(
                        "from TransferRequestEntity where id=:id and userId=:owner",
                        TransferRequestEntity.class)
                .setParameter("id", id)
                .setParameter("owner", owner)
                .setLockMode(lock)
                .getResultList()
                .stream()
                .findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }

    private void append(TransferRequestEntity row, String type) {
        var event =
                OutboxEventEntity.builder()
                        .id(UUID.randomUUID())
                        .aggregateId(row.getId())
                        .eventType(type)
                        .createdAt(row.getUpdatedAt())
                        .nextAttemptAt(row.getUpdatedAt())
                        .payload(
                                mapper.writeValueAsString(
                                        Map.of(
                                                "transferId",
                                                row.getId(),
                                                "status",
                                                row.getStatus())))
                        .build();
        entities.persist(event);
    }
}
