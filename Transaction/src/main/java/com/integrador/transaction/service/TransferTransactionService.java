package com.integrador.transaction.service;

import com.integrador.transaction.dto.*;

import jakarta.persistence.LockModeType;

import lombok.RequiredArgsConstructor;

import com.integrador.transaction.exception.TransferException;
import com.integrador.transaction.entity.*;
import com.integrador.transaction.repository.*;
import com.integrador.transaction.mapper.TransferMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;


import tools.jackson.databind.ObjectMapper;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Map;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class TransferTransactionService {
    private final TransferReservationRepository reservations;
    private final TransferRequestRepository requests;
    private final OutboxEventRepository outbox;
    private final TransferMapper transferMapper;
    private final ObjectMapper mapper;

    public record Reservation(TransferRequestEntity entity, boolean created) {}

    @Transactional
    public Reservation reserve(UUID owner, String key, TransferInput input) {
        UUID id = UUID.randomUUID();
        int inserted = reservations.insert(id, owner, key, input);
        var row = requests.findByUserIdAndIdempotencyKey(owner, key).orElseThrow();
        var view = transferMapper.toView(row);
        if (!view.input().sameContent(input)) {
            throw new TransferException(TransferException.Kind.CONFLICT);
        }
        if (inserted == 1) append(row, "TransferRequestRegistered");
        return new Reservation(row, inserted == 1);
    }

    @Transactional(readOnly = true)
    public TransferRequestEntity get(UUID owner, UUID id) {
        return owned(owner, id, LockModeType.NONE);
    }

    @Transactional
    public TransferRequestEntity beginRetry(UUID owner, UUID id) {
        var row = owned(owner, id, LockModeType.PESSIMISTIC_WRITE);
        if (row.getStatus() == TransferStatus.PENDING) {
            row.setUnresolvedAttempts(row.getUnresolvedAttempts() + 1);
        }
        return row;
    }

    @Transactional
    public TransferRequestEntity finish(UUID owner, UUID id, ExecutionResult result) {
        var row = owned(owner, id, LockModeType.PESSIMISTIC_WRITE);
        if (row.getStatus() != TransferStatus.PENDING) return row;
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
        return row;
    }

    private TransferRequestEntity owned(UUID owner, UUID id, LockModeType lock) {
        return (lock == LockModeType.NONE ? requests.findByIdAndUserId(id, owner)
                : requests.lockOwned(id, owner))
                .orElseThrow(() -> new TransferException(TransferException.Kind.NOT_FOUND));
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
        outbox.save(event);
    }
}
