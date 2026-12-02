package com.bup.account.infrastructure.persistence.adapter;

import com.bup.account.application.port.out.AccountStatusHistoryRepositoryPort;
import com.bup.account.domain.model.AccountStatusHistory;
import com.bup.account.infrastructure.mapper.AccountStatusHistoryPersistenceMapper;
import com.bup.account.infrastructure.persistence.entity.AccountStatusHistoryEntity;
import com.bup.account.infrastructure.persistence.repository.SpringDataAccountStatusHistoryRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.UUID;


@Repository
@RequiredArgsConstructor
public class JpaAccountStatusHistoryRepositoryAdapter implements AccountStatusHistoryRepositoryPort {

    private final SpringDataAccountStatusHistoryRepository repository;

    private final AccountStatusHistoryPersistenceMapper mapper;

    @Override
    public AccountStatusHistory create(AccountStatusHistory history) {
        AccountStatusHistoryEntity entity = mapper.toEntity(history);
        entity = repository.saveAndFlush(entity);
        return mapper.toDomain(entity);
    }

    @Override
    public List<AccountStatusHistory> findByAccountId(UUID accountId) {
        // Se reutiliza la consulta que ya fijaba la convencion de orden (changedAt descendente).
        return mapper.toDomainList(repository.findByAccount_IdOrderByChangedAtDesc(accountId));
    }
}
