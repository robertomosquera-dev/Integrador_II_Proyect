package com.bup.account.application.dto;

import lombok.Builder;

import java.util.UUID;

@Builder
public record TransferResponse(
        String message,
        UUID operationId
) {
}
