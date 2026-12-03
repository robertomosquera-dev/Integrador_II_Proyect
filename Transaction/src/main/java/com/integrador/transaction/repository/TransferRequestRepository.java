package com.integrador.transaction.repository;
import com.integrador.transaction.entity.TransferRequestEntity;
import org.springframework.data.jpa.repository.*;
import jakarta.persistence.LockModeType;
import java.util.*;
public interface TransferRequestRepository extends JpaRepository<TransferRequestEntity, UUID> {
 Optional<TransferRequestEntity> findByUserIdAndIdempotencyKey(UUID userId, String idempotencyKey);
 Optional<TransferRequestEntity> findByIdAndUserId(UUID id, UUID userId);
 @Lock(LockModeType.PESSIMISTIC_WRITE)
 @Query("from TransferRequestEntity where id=:id and userId=:owner")
 Optional<TransferRequestEntity> lockOwned(UUID id, UUID owner);
}
