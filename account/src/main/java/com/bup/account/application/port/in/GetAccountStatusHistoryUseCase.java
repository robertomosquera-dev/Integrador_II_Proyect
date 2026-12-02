package com.bup.account.application.port.in;

import com.bup.account.application.dto.AccountStatusHistoryResponse;

import java.util.List;
import java.util.UUID;

public interface GetAccountStatusHistoryUseCase {

    /** Auditoria de la Account, del cambio mas reciente al mas antiguo. */
    List<AccountStatusHistoryResponse> getStatusHistory(UUID accountId);
}
