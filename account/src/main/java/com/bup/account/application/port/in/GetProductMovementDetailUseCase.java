package com.bup.account.application.port.in;

import com.bup.account.application.dto.ProductMovementDetailResponse;

import java.util.UUID;

public interface GetProductMovementDetailUseCase {
    ProductMovementDetailResponse getProductMovementDetail(UUID productId, UUID operationId);
}
