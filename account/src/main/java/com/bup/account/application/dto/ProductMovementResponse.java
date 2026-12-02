package com.bup.account.application.dto;

import com.bup.account.domain.model.MovementDirection;
import lombok.Builder;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;

@Builder
public record ProductMovementResponse(
        UUID id,
        UUID operationId,
        String operationType,
        MovementDirection direction,
        BigDecimal amount,
        BigDecimal balanceAfter,
        String counterpartyCip,
        String description,
        LocalDateTime createdAt
) {
}
