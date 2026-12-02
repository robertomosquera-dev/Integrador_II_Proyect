package com.bup.account.infrastructure.persistence.adapter;

import com.bup.account.application.dto.TransferRequest;
import com.bup.account.application.port.out.TransferExecutionPort;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class JdbcTransferExecutionAdapter implements TransferExecutionPort {
    private final JdbcTemplate jdbc;

    @Override
    public Optional<UUID> reserveOrFind(String key, UUID userId, TransferRequest request) {
        int inserted = jdbc.update("""
                INSERT INTO transfer_execution (idempotency_key, user_id, source_account_number,
                    destination_cip, destination_account_number, amount, created_at)
                VALUES (?, ?, ?, ?, ?, ?, now()) ON CONFLICT (idempotency_key) DO NOTHING
                """, key, userId, request.productAccountNumber(), request.destinationCip(),
                request.destinationAccountNumber(), request.amount());
        if (inserted == 1) return Optional.empty();
        return jdbc.query("""
                SELECT user_id, source_account_number, destination_cip, destination_account_number,
                       amount, operation_id FROM transfer_execution WHERE idempotency_key = ?
                """, rs -> {
            if (!rs.next()) throw new IllegalStateException("Transfer reservation not found");
            if (!userId.equals(rs.getObject("user_id", UUID.class))
                    || !request.productAccountNumber().equals(rs.getString("source_account_number"))
                    || !request.destinationCip().equals(rs.getString("destination_cip"))
                    || !request.destinationAccountNumber().equals(rs.getString("destination_account_number"))
                    || request.amount().compareTo(rs.getBigDecimal("amount")) != 0) {
                throw new IllegalStateException("Idempotency key was used with different transfer data");
            }
            UUID result = rs.getObject("operation_id", UUID.class);
            if (result == null) throw new IllegalStateException("Transfer result is not available yet");
            return Optional.of(result);
        }, key);
    }

    @Override
    public void complete(String key, UUID operationId) {
        if (jdbc.update("UPDATE transfer_execution SET operation_id = ? WHERE idempotency_key = ?",
                operationId, key) != 1) throw new IllegalStateException("Transfer reservation disappeared");
    }
}
