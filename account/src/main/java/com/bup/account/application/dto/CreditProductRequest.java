package com.bup.account.application.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import lombok.Builder;

import java.math.BigDecimal;

/**
 * Abono de sandbox: solo el importe. El producto llega en la URL y no hay origen del dinero,
 * porque este abono existe unicamente para poder probar con saldo.
 */
@Builder
public record CreditProductRequest(
        @NotNull
        @DecimalMin(value = "0.0", inclusive = false)
        @Digits(integer = 15, fraction = 4)
        BigDecimal amount
) {
}
