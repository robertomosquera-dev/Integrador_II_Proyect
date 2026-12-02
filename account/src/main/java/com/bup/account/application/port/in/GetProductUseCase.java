package com.bup.account.application.port.in;

import com.bup.account.application.dto.ProductResponse;

import java.util.UUID;

public interface GetProductUseCase {

    /** Detalle de un producto del usuario actual, sobre todo su saldo disponible. */
    ProductResponse getProduct(UUID productId);
}
