package com.bup.notification.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import lombok.Builder;

@Builder
@Schema(description = "Error devuelto por el servicio")
public record ErrorResponse(
        @Schema(example = "400") int status,
        @Schema(example = "Bad Request") String error,
        @Schema(example = "email: El correo del destinatario no es valido") String message) {}
