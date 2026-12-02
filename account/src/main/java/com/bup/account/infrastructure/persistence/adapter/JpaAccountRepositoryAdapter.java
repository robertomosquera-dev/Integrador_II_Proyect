package com.bup.account.infrastructure.persistence.adapter;

import com.bup.account.application.port.out.AccountRepositoryPort;
import com.bup.account.domain.model.Account;
import com.bup.account.infrastructure.mapper.AccountPersistenceMapper;
import com.bup.account.infrastructure.persistence.entity.AccountEntity;
import com.bup.account.infrastructure.persistence.repository.SpringDataAccountRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Repository;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.Optional;
import java.util.UUID;


@Repository
@RequiredArgsConstructor
public class JpaAccountRepositoryAdapter implements AccountRepositoryPort {

    private final SpringDataAccountRepository repository;

    private final AccountPersistenceMapper mapper;

    private final JdbcTemplate jdbc;

    @Override
    public void lockUser(UUID userId) {
        // La fila Account aún puede no existir; el bloqueo dura hasta el commit/rollback.
        jdbc.query("SELECT pg_advisory_xact_lock(hashtextextended(?, 0))", rs -> (Void) null, userId.toString());
    }

    //Por ahora algo simple, luego puede cambiar
    @Override
    public Account create(Account accountEntity) {
        AccountEntity entity = mapper.toEntity(accountEntity);
        // saveAndFlush y no save: con el caso de uso dentro de una transaccion, el INSERT se
        // aplazaria hasta el commit y @CreationTimestamp aun no habria escrito created_at.
        entity = repository.saveAndFlush(entity);
        return mapper.toDomain(entity);
    }

    @Override
    public Optional<Account> findByUserId(UUID userId) {
        return repository.findByUserId(userId).map(mapper::toDomain);
    }

    @Override
    public Optional<Account> findByUserIdForUpdate(UUID userId) {
        return repository.findByUserIdForUpdate(userId).map(mapper::toDomain);
    }

    @Override
    public Optional<Account> findById(UUID accountId) {
        return repository.findById(accountId).map(mapper::toDomain);
    }

    @Override
    public Account update(Account account) {
        AccountEntity entity = mapper.toEntity(account);
        entity = repository.saveAndFlush(entity);
        return mapper.toDomain(entity);
    }
}
