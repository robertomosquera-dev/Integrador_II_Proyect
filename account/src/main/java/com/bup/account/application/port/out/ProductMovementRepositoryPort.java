package com.bup.account.application.port.out;

import com.bup.account.domain.model.ProductMovement;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ProductMovementRepositoryPort {

    ProductMovement create(ProductMovement movement);

    /** Movimientos del producto, del mas reciente al mas antiguo. */
    List<ProductMovement> findByProductId(UUID productId);

    Page<ProductMovement> findByProductId(UUID productId, Pageable pageable);

    Optional<ProductMovement> findByProductIdAndOperationId(UUID productId, UUID operationId);

    /**
     * Flujo global de movimientos para la tabla del administrador. Los limites de importe son
     * opcionales; el filtrado, el orden y el recorte de la pagina los resuelve la base de datos.
     */
    Page<ProductMovement> findAll(BigDecimal minAmount, BigDecimal maxAmount, Pageable pageable);
}
