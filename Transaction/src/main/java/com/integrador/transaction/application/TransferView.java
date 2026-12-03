package com.integrador.transaction.application;

import com.integrador.transaction.persistence.TransferRequestEntity;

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
    public static TransferView from(TransferRequestEntity row) {
        return new TransferView(
                row.getId(),
                row.getStatus(),
                row.getProductAccountNumber(),
                row.getDestinationCip(),
                row.getDestinationAccountNumber(),
                row.getAmount(),
                row.getCurrency(),
                row.getDescription(),
                row.getAccountOperationId(),
                row.getRejectionCode(),
                row.getCreatedAt(),
                row.getUpdatedAt(),
                row.getCompletedAt());
    }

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
