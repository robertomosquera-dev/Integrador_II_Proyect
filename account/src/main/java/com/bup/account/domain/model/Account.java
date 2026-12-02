package com.bup.account.domain.model;

import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * Relacion bancaria general del usuario con la plataforma: un usuario tiene una unica Account,
 * y la Account agrupa los productos que posee.
 * <p>
 * No es una cuenta de ahorro ni una cuenta corriente concreta, por lo que no tiene saldo, alias
 * ni CIP: eso vive en {@link Product}.
 */
@Getter
@Builder
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class Account {

    private UUID id;

    private UUID userId;

    private String ownerFullName;

    private AccountStatus status;

    @Builder.Default
    private LocalDateTime openedAt = LocalDateTime.now();

    private LocalDateTime closedAt;

    private LocalDateTime createdAt;

    private LocalDateTime updatedAt;

    public void changeStatus(AccountStatus newStatus){
        this.status.validateTransitionTo(newStatus);
        this.status = newStatus;
        if (newStatus == AccountStatus.CLOSED){
            this.closedAt = LocalDateTime.now();
        }
    }

    public void open(){
        if (status != null){
            throw new IllegalStateException("Account already opened");
        }
        this.status = AccountStatus.ACTIVE;
    }

}
