package com.bup.account.application.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.math.BigDecimal;

public record ValidProductRequest(
        @NotBlank String productAccountNumber,
        @NotNull @DecimalMin(value = "0.0001") BigDecimal amount
) {
}
