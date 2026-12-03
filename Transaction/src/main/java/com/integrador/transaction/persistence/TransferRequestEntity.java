package com.integrador.transaction.persistence;

import com.integrador.transaction.application.TransferErrorCode;
import com.integrador.transaction.application.TransferStatus;

import jakarta.persistence.*;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(
        name = "transfer_request",
        uniqueConstraints = @UniqueConstraint(columnNames = {"user_id", "idempotency_key"}),
        indexes = {
            @Index(
                    name = "idx_tr_product_account_created",
                    columnList = "product_account_number, created_at DESC"),
            @Index(name = "idx_tr_user_created", columnList = "user_id, created_at DESC"),
            @Index(name = "idx_tr_status", columnList = "status")
        })
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class TransferRequestEntity {

    @Id
    @Column(name = "id", nullable = false)
    private UUID id;

    @Column(name = "idempotency_key", nullable = false, length = 64)
    private String idempotencyKey;

    @Column(name = "user_id", nullable = false)
    private UUID userId;

    @Column(name = "product_account_number", nullable = false, length = 16)
    private String productAccountNumber;

    @Column(name = "destination_cip", nullable = false, length = 20)
    private String destinationCip;

    @Column(name = "destination_account_number", nullable = false, length = 16)
    private String destinationAccountNumber;

    @Column(name = "amount", nullable = false, precision = 19, scale = 4)
    private BigDecimal amount;

    @org.hibernate.annotations.JdbcTypeCode(org.hibernate.type.SqlTypes.CHAR)
    @Column(name = "currency", nullable = false, length = 3, columnDefinition = "char(3)")
    private String currency;

    @Column(name = "description", length = 140)
    private String description;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private TransferStatus status;

    @Enumerated(EnumType.STRING)
    @Column(name = "rejection_code", length = 40)
    private TransferErrorCode rejectionCode;

    @Column(name = "rejection_detail", length = 255)
    private String rejectionDetail;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Column(name = "completed_at")
    private Instant completedAt;

    @Column(name = "account_operation_id")
    private UUID accountOperationId;

    @Column(name = "recovery_required", nullable = false)
    private boolean recoveryRequired;

    @Column(name = "unresolved_attempts", nullable = false)
    private int unresolvedAttempts;
}
