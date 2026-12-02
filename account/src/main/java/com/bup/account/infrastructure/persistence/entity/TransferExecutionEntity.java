package com.bup.account.infrastructure.persistence.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/** JPA schema mapping for tests using ddl-auto; writes use an atomic PostgreSQL INSERT. */
@Entity
@Table(name = "transfer_execution")
public class TransferExecutionEntity {
    @Id @Column(name = "idempotency_key", length = 64, nullable = false)
    private String idempotencyKey;
    @Column(name = "user_id", nullable = false)
    private UUID userId;
    @Column(name = "source_account_number", length = 16, nullable = false)
    private String sourceAccountNumber;
    @Column(name = "destination_cip", length = 20, nullable = false)
    private String destinationCip;
    @Column(name = "destination_account_number", length = 16, nullable = false)
    private String destinationAccountNumber;
    @Column(name = "amount", nullable = false, precision = 19, scale = 4)
    private BigDecimal amount;
    @Column(name = "operation_id", unique = true)
    private UUID operationId;
    @Column(name = "created_at", nullable = false)
    private Instant createdAt;
}
