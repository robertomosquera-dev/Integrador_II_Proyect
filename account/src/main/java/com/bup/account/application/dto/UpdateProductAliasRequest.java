package com.bup.account.application.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Builder;

@Builder
public record UpdateProductAliasRequest(
        @NotBlank
        @Size(max = 255)
        String alias
) {
}
