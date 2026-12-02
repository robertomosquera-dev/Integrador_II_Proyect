package com.bup.account.application.port.out;

import com.bup.account.application.dto.TransferRequest;
import java.util.Optional;
import java.util.UUID;

/** Durable reservation and result for an idempotent money movement. */
public interface TransferExecutionPort {
    Optional<UUID> reserveOrFind(String key, UUID userId, TransferRequest request);
    void complete(String key, UUID operationId);
}
