package com.bup.account.application.dto;

import com.bup.account.domain.model.AccountStatus;
import lombok.Builder;

import java.time.LocalDateTime;
import java.util.UUID;

@Builder
public record AccountStatusHistoryResponse(
        UUID id,
        AccountStatus previousStatus,
        AccountStatus newStatus,
        String reason,
        UUID changedBy,
        LocalDateTime changedAt
) {
}
