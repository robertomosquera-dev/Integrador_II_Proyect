package com.bup.account.infrastructure.persistence.repository;

import com.bup.account.domain.model.MovementDirection;
import com.bup.account.infrastructure.persistence.entity.ProductMovementEntity;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.util.UUID;
import java.util.Optional;

@Repository
public interface SpringDataProductMovementRepository extends JpaRepository<ProductMovementEntity, UUID> {

    Page<ProductMovementEntity> findByProduct_IdOrderByCreatedAtDesc(UUID productId, Pageable pageable);

    Page<ProductMovementEntity> findByProduct_Id(UUID productId, Pageable pageable);

    Optional<ProductMovementEntity> findByProduct_IdAndOperationId(UUID productId, UUID operationId);

    boolean existsByOperationIdAndProduct_IdAndDirection(UUID operationId,
                                                         UUID productId,
                                                         MovementDirection direction);

    @Query("""
            SELECT COALESCE(SUM(
                       CASE WHEN m.direction = com.bup.account.domain.model.MovementDirection.CREDIT
                            THEN m.amount ELSE -m.amount END), 0)
              FROM ProductMovementEntity m
             WHERE m.product.id = :productId
            """)
    BigDecimal sumSignedAmountByProductId(@Param("productId") UUID productId);

    /**
     * Flujo global con filtro opcional de importe, para la tabla del administrador.
     * <p>
     * Los limites nulos se neutralizan dentro del WHERE, asi que una sola consulta cubre las
     * cuatro combinaciones. El JOIN FETCH evita una consulta por fila al mapear el producto, y
     * es seguro con paginacion por tratarse de asociaciones *-a-uno; el countQuery se escribe
     * aparte porque el fetch no debe aparecer en el conteo.
     */
    @Query(value = """
            SELECT m FROM ProductMovementEntity m
              LEFT JOIN FETCH m.product p
              LEFT JOIN FETCH p.account
             WHERE (:minAmount IS NULL OR m.amount >= :minAmount)
               AND (:maxAmount IS NULL OR m.amount <= :maxAmount)
            """,
            countQuery = """
            SELECT COUNT(m) FROM ProductMovementEntity m
             WHERE (:minAmount IS NULL OR m.amount >= :minAmount)
               AND (:maxAmount IS NULL OR m.amount <= :maxAmount)
            """)
    Page<ProductMovementEntity> findAllFiltered(@Param("minAmount") BigDecimal minAmount,
                                                @Param("maxAmount") BigDecimal maxAmount,
                                                Pageable pageable);
}
