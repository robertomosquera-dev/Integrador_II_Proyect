package com.bup.account.application.port.in;

import com.bup.account.application.dto.ProductResponse;
import com.bup.account.application.dto.UpdateProductStatusRequest;
import java.util.UUID;

public interface ChangeProductStatusUseCase {
    ProductResponse changeStatus(UUID productId, UpdateProductStatusRequest request);
}
