package com.bup.account.application.port.in;

import com.bup.account.application.dto.ProductResponse;

import java.util.List;

public interface GetProductsUseCase {

    /** Productos del usuario actual, nunca los de otro. */
    List<ProductResponse> getProducts();
}
