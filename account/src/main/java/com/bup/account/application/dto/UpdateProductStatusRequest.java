package com.bup.account.application.dto;

import com.bup.account.domain.model.ProductStatus;
import jakarta.validation.constraints.NotNull;

public record UpdateProductStatusRequest(@NotNull ProductStatus status) {
}
