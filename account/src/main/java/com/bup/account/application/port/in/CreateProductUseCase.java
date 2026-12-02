package com.bup.account.application.port.in;

import com.bup.account.application.dto.CreateProductRequest;
import com.bup.account.application.dto.ProductResponse;

public interface CreateProductUseCase {

    ProductResponse createProduct(CreateProductRequest request);

    ProductResponse createInitialProduct(java.util.UUID userId);
}
