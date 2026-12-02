package com.bup.account.application.port.out;


import com.bup.account.domain.model.Account;

import java.util.Optional;
import java.util.UUID;

public interface AccountRepositoryPort {
    Account create(Account accountEntity);

    void lockUser(UUID userId);

    /** La relacion con el usuario es 1:1, por eso devuelve como mucho una Account. */
    Optional<Account> findByUserId(UUID userId);

    /** Serializa altas y reactivaciones de productos dentro de una misma cuenta. */
    Optional<Account> findByUserIdForUpdate(UUID userId);

    Optional<Account> findById(UUID accountId);

    Account update(Account account);
}
