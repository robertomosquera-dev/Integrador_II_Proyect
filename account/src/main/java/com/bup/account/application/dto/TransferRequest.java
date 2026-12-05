package com.bup.account.application.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Builder;

import java.math.BigDecimal;

@Builder
public record TransferRequest(
        @NotBlank
        @Pattern(regexp = "\\d{16}", message = "productAccountNumber must contain exactly 16 digits")
        String productAccountNumber,
        @NotBlank
        @Pattern(regexp = "\\d{20}", message = "destinationCip must contain exactly 20 digits")
        String destinationCip,
        @NotBlank
        @Pattern(regexp = "\\d{16}", message = "destinationAccountNumber must contain exactly 16 digits")
        String destinationAccountNumber,
        @NotNull
        @DecimalMin(value = "0.0", inclusive = false)
        @Digits(integer = 15, fraction = 4)
        BigDecimal amount,
        @Size(max = 140) String description
) {
}
