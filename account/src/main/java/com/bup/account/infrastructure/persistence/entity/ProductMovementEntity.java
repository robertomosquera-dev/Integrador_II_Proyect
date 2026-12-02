package com.bup.account.infrastructure.persistence.entity;

import com.bup.account.domain.model.MovementDirection;
import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.CreationTimestamp;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;

@AllArgsConstructor
@NoArgsConstructor
@Data
@EqualsAndHashCode(onlyExplicitlyIncluded = true)
@Builder
@Entity
@Table(
        name = "account_movements",
        uniqueConstraints = {
                @UniqueConstraint(
                        name = "uk_account_movements_operation_product_direction",
                        columnNames = {"operation_id", "product_id", "direction"}
                )
        }
)
public class ProductMovementEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @EqualsAndHashCode.Include
    private UUID id;

    /**
     * Producto sobre el que se aplica el movimiento. Apunta al Product y no a la Account porque
     * el saldo vive en el producto: dos movimientos de una transferencia interna comparten
     * Account, y solo el producto distingue el debito del credito.
     */
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(
            name = "product_id",
            nullable = false,
            foreignKey = @ForeignKey(name = "fk_account_movements_product")
    )
    @ToString.Exclude
    private ProductEntity product;

    @Column(name = "operation_id", nullable = false)
    private UUID operationId;

    @Column(name = "operation_type", length = 50, nullable = false)
    private String operationType;

    @Enumerated(EnumType.STRING)
    @Column(name = "direction", length = 10, nullable = false)
    private MovementDirection direction;

    @Column(precision = 19, scale = 4, nullable = false)
    private BigDecimal amount;

    @Column(name = "balance_after", precision = 19, scale = 4, nullable = false)
    private BigDecimal balanceAfter;

    @Column(name = "counterparty_cip", length = 20)
    private String counterpartyCip;

    @Column(length = 255)
    private String description;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;
}
