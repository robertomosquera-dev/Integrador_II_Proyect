package com.bup.account.application.dto;

import com.bup.account.domain.model.MovementDirection;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Builder;

import java.math.BigDecimal;
import java.util.UUID;

@Builder
public record CreateProductMovementRequest(
        @NotNull
        UUID accountId,
        @NotNull
        UUID operationId,
        @NotBlank
        @Size(max = 50)
        String operationType,
        @NotNull
        MovementDirection direction,
        @NotNull
        @DecimalMin(value = "0.0", inclusive = false)
        @Digits(integer = 15, fraction = 4)
        BigDecimal amount,
        @Size(max = 20)
        String counterpartyCip,
        @Size(max = 255)
        String description
) {
}
