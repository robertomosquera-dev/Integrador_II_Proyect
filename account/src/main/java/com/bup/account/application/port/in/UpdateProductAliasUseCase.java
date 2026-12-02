package com.bup.account.application.port.in;

import com.bup.account.application.dto.ProductResponse;
import com.bup.account.application.dto.UpdateProductAliasRequest;

import java.util.UUID;

public interface UpdateProductAliasUseCase {

    ProductResponse updateAlias(UUID productId, UpdateProductAliasRequest request);
}
