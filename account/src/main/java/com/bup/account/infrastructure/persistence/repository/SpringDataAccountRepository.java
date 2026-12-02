package com.bup.account.infrastructure.persistence.repository;

import com.bup.account.infrastructure.persistence.entity.AccountEntity;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Optional;
import java.util.UUID;

@Repository
public interface SpringDataAccountRepository extends JpaRepository<AccountEntity, UUID> {

    /** La relacion User-Account es 1:1 y user_id es unico, por eso no devuelve una lista. */
    Optional<AccountEntity> findByUserId(UUID userId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT a FROM AccountEntity a WHERE a.userId = :userId")
    Optional<AccountEntity> findByUserIdForUpdate(@Param("userId") UUID userId);

    /**
     * Bloqueo pesimista de la fila de la cuenta (SELECT ... FOR UPDATE).
     * <p>
     * Se usa cuando además de mover el saldo hay que conocer el saldo resultante para
     * escribir {@code balance_after} en el movimiento. El bloqueo dura hasta el final de la
     * transacción, por lo que dos débitos concurrentes sobre la misma cuenta se serializan.
     * <p>
     * Al bloquear dos cuentas en una transferencia, hazlo siempre en un orden estable
     * (por ejemplo, ordenando por id) para no provocar interbloqueos.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT a FROM AccountEntity a WHERE a.id = :id")
    Optional<AccountEntity> findByIdForUpdate(@Param("id") UUID id);

}
