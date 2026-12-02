package com.bup.account.application.dto;

import com.bup.account.domain.model.MovementDirection;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;

public record ProductMovementDetailResponse(UUID id, UUID operationId, UUID productId, String operationType,
        MovementDirection direction, BigDecimal amount, String currency, BigDecimal balanceAfter,
        String counterpartyCip, String description, LocalDateTime createdAt) {
}
