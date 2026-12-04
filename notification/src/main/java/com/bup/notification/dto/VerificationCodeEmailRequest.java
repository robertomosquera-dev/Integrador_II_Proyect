package com.bup.notification.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;

import lombok.Builder;

/**
 * Codigo de verificacion emitido por Identity Service.
 *
 * <p>Notification Service no genera, valida, almacena ni caduca el codigo: lo recibe y lo coloca en
 * la plantilla. {@code purpose} y {@code expiresIn} son opcionales y solo se muestran si Identity
 * los envia; {@code expiresIn} llega como texto ya formateado ("15 minutos"), aqui no se calcula
 * ningun vencimiento.
 */
@Builder
@Schema(description = "Codigo de verificacion emitido por Identity Service")
public record VerificationCodeEmailRequest(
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
                String userName,
        @Schema(
                        description = "Codigo generado por Identity Service; se muestra tal cual",
                        example = "483921")
                @NotBlank(message = "El codigo de verificacion es obligatorio")
                String verificationCode,
        @Schema(
                        description = "Motivo de la verificacion, si Identity lo informa",
                        example = "Cambio de dispositivo")
                String purpose,
        @Schema(
                        description =
                                "Validez del codigo, ya formateada por Identity; aqui no se"
                                    + " calcula",
                        example = "15 minutos")
                String expiresIn) {}
