package com.bup.account.application.dto;

import com.bup.account.domain.model.ProductType;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Builder;

/**
 * El cliente solo elige el tipo y el alias. El saldo inicial (0) y la moneda (PEN) los fija el
 * backend, por eso no aparecen aqui.
 */
@Builder
public record CreateProductRequest(
        @NotNull
        ProductType type,
        @NotBlank
        @Size(max = 255)
        String alias
) {
}
