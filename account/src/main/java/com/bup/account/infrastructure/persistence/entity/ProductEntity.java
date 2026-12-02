package com.bup.account.infrastructure.persistence.entity;

import com.bup.account.domain.model.ProductStatus;
import com.bup.account.domain.model.ProductType;
import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;

/**
 * Producto bancario que pertenece a la {@link AccountEntity} de un usuario. Aqui viven el saldo,
 * el alias y el tipo de producto.
 * <p>
 * La FK esta en esta tabla ({@code account_id}) y la relacion es unidireccional: Account no
 * expone una coleccion de productos, igual que el resto de relaciones del proyecto.
 */
@AllArgsConstructor
@NoArgsConstructor
@Data
@EqualsAndHashCode(onlyExplicitlyIncluded = true)
@Builder
@Entity
@Table(
        name = "products",
        uniqueConstraints = {
                @UniqueConstraint(
                        name = "uk_products_card_number",
                        columnNames = {"card_number"}
                ),
                @UniqueConstraint(
                        name = "uk_products_cip",
                        columnNames = {"cip"}
                )
        }
)
public class ProductEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @EqualsAndHashCode.Include
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(
            name = "account_id",
            nullable = false,
            foreignKey = @ForeignKey(name = "fk_products_account")
    )
    @ToString.Exclude
    private AccountEntity account;

    @Enumerated(EnumType.STRING)
    @Column(name = "type", length = 20, nullable = false)
    private ProductType type;

    @Column(length = 255, nullable = false)
    private String alias;

    @Column(precision = 19, scale = 4, nullable = false)
    private BigDecimal balance;

    @Column(length = 3, nullable = false)
    @Builder.Default
    private String currency = "PEN";

    @Enumerated(EnumType.STRING)
    @Column(length = 20, nullable = false)
    private ProductStatus status;

    @Column(name = "cip", length = 20, nullable = false)
    private String cip;

    @Column(name = "card_number", length = 16, nullable = false)
    private String cardNumber;

    @Column(name = "opened_at", nullable = false)
    @Builder.Default
    private LocalDateTime openedAt = LocalDateTime.now();

    @Column(name = "closed_at")
    private LocalDateTime closedAt;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at")
    private LocalDateTime updatedAt;
}
