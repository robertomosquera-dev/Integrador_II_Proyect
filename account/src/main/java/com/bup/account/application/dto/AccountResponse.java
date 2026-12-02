package com.bup.account.application.dto;

import com.bup.account.domain.model.AccountStatus;
import lombok.Builder;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

@Builder
public record AccountResponse(
        UUID id,
        UUID userId,
        AccountStatus status,
        List<ProductResponse> products,
        LocalDateTime openedAt,
        LocalDateTime closedAt,
        LocalDateTime createdAt,
        LocalDateTime updatedAt
) {
}
