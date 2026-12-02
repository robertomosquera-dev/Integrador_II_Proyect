package com.bup.account.application.dto;

import com.bup.account.domain.model.AccountStatus;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Builder;

/**
 * Solicitud de cambio de estado. No lleva usuario: quien lo hace sale del contexto de
 * autenticacion y termina en {@code changedBy} del historial.
 */
@Builder
public record UpdateAccountStatusRequest(
        @NotNull
        AccountStatus status,
        @NotBlank
        @Size(max = 255)
        String reason
) {
}
