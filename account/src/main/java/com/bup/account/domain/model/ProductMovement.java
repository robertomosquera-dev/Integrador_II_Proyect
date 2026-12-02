package com.bup.account.domain.model;

import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;

@Getter
@Builder
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class ProductMovement {

    private final UUID id;

    private final Product product;

    private final UUID operationId;

    private final String operationType;

    private final MovementDirection direction;

    private final BigDecimal amount;

    private final BigDecimal balanceAfter;

    private final String counterpartyCip;

    private final String description;

    private final LocalDateTime createdAt;
}
