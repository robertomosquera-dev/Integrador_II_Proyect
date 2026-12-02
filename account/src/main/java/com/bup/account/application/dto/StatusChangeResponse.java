package com.bup.account.application.dto;

import lombok.Builder;

/** Respuesta minima del cambio de estado: el detalle se consulta en el historial. */
@Builder
public record StatusChangeResponse(
        String message
) {
}
