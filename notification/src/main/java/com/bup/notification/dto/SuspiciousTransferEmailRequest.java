package com.bup.notification.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import lombok.Builder;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * Operacion que Fraud Service ya clasifico como sospechosa.
 *
 * <p>Aqui no se evalua nada: la decision llega tomada y este servicio solo avisa al usuario de que
 * la operacion esta en revision. {@code reason} es opcional y se muestra unicamente si Fraud lo
 * envia.
 */
@Builder
@Schema(description = "Operacion que Fraud Service ya clasifico como sospechosa")
public record SuspiciousTransferEmailRequest(
        @Schema(
                        description =
                                "Correo del destinatario; delivered@resend.dev es el buzon de"
                                    + " pruebas del proveedor",
                        example = "delivered@resend.dev")
                @NotBlank(message = "El correo del destinatario es obligatorio")
                @Email(message = "El correo del destinatario no es valido")
                String email,
        @Schema(description = "Nombre con el que se saluda al usuario; opcional", example = "Juan")
                String userName,
        @Schema(description = "Monto de la operacion en revision", example = "5000.00")
                @NotNull(message = "El monto es obligatorio")
                @DecimalMin(
                        value = "0.0",
                        inclusive = false,
                        message = "El monto debe ser mayor que cero")
                @Digits(integer = 15, fraction = 4, message = "El monto no tiene un formato valido")
                BigDecimal amount,
        @Schema(description = "Moneda del monto", example = "PEN")
                @NotBlank(message = "La moneda es obligatoria")
                String currency,
        @Schema(description = "Fecha y hora de la operacion", example = "2026-09-06T17:00:00")
                @NotNull(message = "La fecha de la operacion es obligatoria")
                LocalDateTime date,
        @Schema(description = "Origen de los fondos", example = "Cuenta bancaria")
                @NotBlank(message = "El origen es obligatorio")
                String source,
        @Schema(description = "Destino de los fondos", example = "Cuenta destino")
                @NotBlank(message = "El destino es obligatorio")
                String destination,
        @Schema(
                        description =
                                "Motivo indicado por Fraud Service; opcional, no se genera aqui",
                        example = "Operacion inusual")
                String reason) {}
