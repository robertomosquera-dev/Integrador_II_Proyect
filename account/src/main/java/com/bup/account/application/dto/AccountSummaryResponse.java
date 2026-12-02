package com.bup.account.application.dto;

import com.bup.account.domain.model.AccountStatus;

import java.math.BigDecimal;
import java.util.UUID;

public record AccountSummaryResponse(UUID accountId, AccountStatus status, String currency,
                                     BigDecimal totalBalance, long productsCount, long activeProductsCount) {
}
