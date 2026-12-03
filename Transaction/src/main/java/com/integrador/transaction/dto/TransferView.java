package com.integrador.transaction.dto;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record TransferView(
        UUID transferId,
        TransferStatus status,
        String productAccountNumber,
        String destinationCip,
        String destinationAccountNumber,
        BigDecimal amount,
        String currency,
        String description,
        UUID operationId,
        TransferErrorCode rejectionCode,
        Instant createdAt,
        Instant updatedAt,
        Instant completedAt) {
    public TransferInput input() {
        return new TransferInput(
                productAccountNumber,
                destinationCip,
                destinationAccountNumber,
                amount,
                currency,
                description);
    }
}
