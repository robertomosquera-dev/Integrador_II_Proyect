package com.bup.account.domain.model;

import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;

import java.time.LocalDateTime;
import java.util.UUID;

@Getter
@Builder
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class AccountStatusHistory {

    private final UUID id;

    /**
     * Cuenta cuyo estado cambió. Igual que en {@link ProductMovement}, la referencia es
     * unidireccional para que el grafo no tenga ciclos.
     */
    private final Account account;

    private final AccountStatus previousStatus;

    private final AccountStatus newStatus;

    private final String reason;

    private final UUID changedBy;

    private final LocalDateTime changedAt;
}
