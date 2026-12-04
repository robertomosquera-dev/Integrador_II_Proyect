package com.bup.notification.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;

import lombok.Builder;

/**
 * Datos del registro completado en Identity Service.
 *
 * <p>El nombre de la plataforma no viaja en la peticion: sale siempre de la configuracion del
 * servicio.
 */
@Builder
@Schema(description = "Registro completado en Identity Service")
public record WelcomeEmailRequest(
        @Schema(
                        description =
                                "Correo del destinatario; delivered@resend.dev es el buzon de"
                                    + " pruebas del proveedor",
                        example = "delivered@resend.dev")
                @NotBlank(message = "El correo del destinatario es obligatorio")
                @Email(message = "El correo del destinatario no es valido")
                String email,
        @Schema(description = "Nombre con el que se saluda al usuario", example = "Juan")
                @NotBlank(message = "El nombre del usuario es obligatorio")
                String userName) {}
