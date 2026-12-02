package com.bup.account.infrastructure.persistence.repository;

import com.bup.account.infrastructure.persistence.entity.AccountStatusHistoryEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.UUID;

@Repository
public interface SpringDataAccountStatusHistoryRepository
        extends JpaRepository<AccountStatusHistoryEntity, UUID> {

    /** Trazabilidad de la cuenta: quién cambió el estado, cuándo y por qué. */
    List<AccountStatusHistoryEntity> findByAccount_IdOrderByChangedAtDesc(UUID accountId);
}
