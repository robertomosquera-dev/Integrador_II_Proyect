package com.integrador.transaction.repository;
import com.integrador.transaction.dto.TransferInput;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import java.util.UUID;
@Repository
@RequiredArgsConstructor
public class TransferReservationRepository {
 private final JdbcTemplate jdbc;
 public int insert(UUID id, UUID owner, String key, TransferInput input) {
        return
                jdbc.update(
                        """
                        INSERT INTO transfer_request
                          (id,user_id,idempotency_key,product_account_number,destination_cip,destination_account_number,
                           amount,currency,description,status,created_at,updated_at)
                        VALUES (?,?,?,?,?,?,?,?,?,'PENDING',now(),now())
                        ON CONFLICT (user_id,idempotency_key) DO NOTHING
                        """,
                        id,
                        owner,
                        key,
                        input.productAccountNumber(),
                        input.destinationCip(),
                        input.destinationAccountNumber(),
                        input.amount(),
                        input.currency(),
                        input.description());

 }
}
