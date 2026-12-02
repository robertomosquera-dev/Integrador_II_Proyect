package com.bup.account.application.service;

import com.bup.account.application.dto.AccountStatusHistoryResponse;
import com.bup.account.application.mapper.AccountStatusHistoryDtoMapper;
import com.bup.account.application.port.in.GetAccountStatusHistoryUseCase;
import com.bup.account.application.port.out.AccountRepositoryPort;
import com.bup.account.application.port.out.AccountStatusHistoryRepositoryPort;
import com.bup.account.application.port.out.CurrentUserPort;
import com.bup.account.domain.model.Account;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class AccountStatusHistoryService implements GetAccountStatusHistoryUseCase {

    private final AccountStatusHistoryRepositoryPort accountStatusHistoryRepositoryPort;

    private final AccountRepositoryPort accountRepositoryPort;

    private final CurrentUserPort currentUserPort;

    private final AccountStatusHistoryDtoMapper accountStatusHistoryDtoMapper;

    @Override
    @Transactional(readOnly = true)
    public List<AccountStatusHistoryResponse> getStatusHistory(UUID accountId) {

        // La pertenencia se comprueba antes de leer nada del historial.
        UUID currentUserId = currentUserPort.getCurrentUserId();
        Account account = accountRepositoryPort.findById(accountId)
                .orElseThrow(() -> new IllegalArgumentException("Account not found: " + accountId));

        if (!currentUserId.equals(account.getUserId())) {
            throw new IllegalStateException("Account does not belong to the current user");
        }

        return accountStatusHistoryDtoMapper.toResponseList(
                accountStatusHistoryRepositoryPort.findByAccountId(accountId));
    }
}
