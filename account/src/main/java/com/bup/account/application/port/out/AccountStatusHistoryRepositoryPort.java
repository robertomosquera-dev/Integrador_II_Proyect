package com.bup.account.application.port.out;

import com.bup.account.domain.model.AccountStatusHistory;

import java.util.List;
import java.util.UUID;

/**
 * Solo escritura de nuevos registros y lectura: el historial es una auditoria, no se modifica
 * ni se borra.
 */
public interface AccountStatusHistoryRepositoryPort {

    AccountStatusHistory create(AccountStatusHistory history);

    /** Historial de la Account, del cambio mas reciente al mas antiguo. */
    List<AccountStatusHistory> findByAccountId(UUID accountId);
}
