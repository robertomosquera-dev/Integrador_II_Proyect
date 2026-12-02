package com.bup.account.application.port.in;

import com.bup.account.application.dto.PageResponse;
import com.bup.account.application.dto.ProductMovementResponse;

import java.util.UUID;

public interface GetProductHistoryUseCase {
    PageResponse<ProductMovementResponse> getProductHistory(UUID productId, int page, int size);
}
