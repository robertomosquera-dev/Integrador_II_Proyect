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

 @Query(value = """
     SELECT destination_cip AS "destinationCip",
            destination_account_number AS "destinationAccountNumber",
            MAX(completed_at) AS "lastTransferAt"
     FROM transfer_request
     WHERE user_id = :owner AND status = 'COMPLETED'
     GROUP BY destination_cip, destination_account_number
     ORDER BY MAX(completed_at) DESC, destination_cip ASC, destination_account_number ASC
     LIMIT :limit
     """, nativeQuery = true)
 List<com.integrador.transaction.dto.RecentRecipientProjection> findRecentRecipients(UUID owner, int limit);
}
