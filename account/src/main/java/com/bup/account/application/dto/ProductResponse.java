package com.bup.account.application.dto;

import com.bup.account.domain.model.ProductStatus;
import com.bup.account.domain.model.ProductType;
import lombok.Builder;

import java.math.BigDecimal;
import java.util.UUID;

@Builder
public record ProductResponse(
        UUID id,
        ProductType type,
        String alias,
        BigDecimal balance,
        String currency,
        ProductStatus status,
        String cip,
        String cardNumber
) {
}
