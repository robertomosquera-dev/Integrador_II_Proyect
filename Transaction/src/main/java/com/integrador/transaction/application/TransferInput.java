package com.integrador.transaction.application;

import jakarta.validation.constraints.*;

import java.math.BigDecimal;
import java.util.Objects;

public record TransferInput(
        @NotNull @Pattern(regexp = "[0-9]{16}") String productAccountNumber,
        @NotNull @Pattern(regexp = "[0-9]{20}") String destinationCip,
        @NotNull @Pattern(regexp = "[0-9]{16}") String destinationAccountNumber,
        @NotNull @Positive @Digits(integer = 15, fraction = 4) BigDecimal amount,
        @NotNull @Pattern(regexp = "PEN") String currency,
        @Size(max = 140) String description) {

    @com.fasterxml.jackson.annotation.JsonIgnore
    @AssertTrue(message = "Source and destination accounts must be different")
    public boolean isDistinctDestination() {
        return productAccountNumber == null
                || !productAccountNumber.equals(destinationAccountNumber);
    }

    public boolean sameContent(TransferInput other) {
        return productAccountNumber.equals(other.productAccountNumber)
                && destinationCip.equals(other.destinationCip)
                && destinationAccountNumber.equals(other.destinationAccountNumber)
                && currency.equals(other.currency)
                && amount.compareTo(other.amount) == 0
                && Objects.equals(description, other.description);
    }
}
