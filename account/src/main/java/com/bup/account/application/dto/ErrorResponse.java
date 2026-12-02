package com.bup.account.application.dto;

import lombok.Builder;

@Builder
public record ErrorResponse(
        int status,
        String error,
        String message,
        String code
) {
}
