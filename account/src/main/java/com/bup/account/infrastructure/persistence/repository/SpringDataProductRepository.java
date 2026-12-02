package com.bup.account.infrastructure.persistence.repository;

import com.bup.account.domain.model.ProductStatus;
import com.bup.account.infrastructure.persistence.entity.ProductEntity;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface SpringDataProductRepository extends JpaRepository<ProductEntity, UUID> {

    @Query("SELECT p.id FROM ProductEntity p WHERE p.account.userId = :userId")
    List<UUID> findIdsByUserId(@Param("userId") UUID userId);

    List<ProductEntity> findByAccount_UserId(UUID userId);

    Optional<ProductEntity> findByCip(String cip);

    Optional<ProductEntity> findByCardNumber(String cardNumber);

    Optional<ProductEntity> findByCipAndCardNumber(String cip, String cardNumber);

    Optional<ProductEntity> findByAccount_UserIdAndCardNumber(UUID userId, String cardNumber);

    long countByAccount_IdAndStatus(UUID accountId, ProductStatus status);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT p FROM ProductEntity p WHERE p.id = :id")
    Optional<ProductEntity> findByIdForUpdate(@Param("id") UUID id);


    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            UPDATE ProductEntity p
               SET p.balance = p.balance - :amount
             WHERE p.id = :productId
               AND p.status = ProductStatus.ACTIVE
               AND p.account.id IN (SELECT a.id FROM AccountEntity a
                                    WHERE a.status = AccountStatus.ACTIVE)
               AND p.balance >= :amount
            """)
    int debit(@Param("productId") UUID productId, @Param("amount") BigDecimal amount);


    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            UPDATE ProductEntity p
               SET p.balance = p.balance + :amount
             WHERE p.id = :productId
               AND p.status = ProductStatus.ACTIVE
               AND p.account.id IN (SELECT a.id FROM AccountEntity a
                                    WHERE a.status = AccountStatus.ACTIVE)
            """)
    int credit(@Param("productId") UUID productId, @Param("amount") BigDecimal amount);
}
