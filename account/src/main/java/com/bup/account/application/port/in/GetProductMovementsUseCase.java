package com.bup.account.application.port.in;

import com.bup.account.application.dto.ProductMovementResponse;

import java.util.List;
import java.util.UUID;

public interface GetProductMovementsUseCase {

    /** Historial de un producto del usuario actual, del mas reciente al mas antiguo. */
    List<ProductMovementResponse> getProductMovements(UUID productId);
}
