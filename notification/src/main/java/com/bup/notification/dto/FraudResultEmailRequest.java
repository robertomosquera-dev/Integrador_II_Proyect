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
 * Resultado final de la revision publicado por Fraud Service.
 *
 * <p>{@code fraudResult} se muestra tal cual llega; este servicio no lo interpreta ni lo decide.
 * {@code source} y {@code destination} son opcionales porque el resultado puede llegar sin ellos.
 */
@Builder
@Schema(description = "Resultado final de la revision publicado por Fraud Service")
public record FraudResultEmailRequest(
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
        @Schema(description = "Monto de la operacion revisada", example = "5000.00")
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
        @Schema(
                        description = "Resultado que publica Fraud Service; se muestra tal cual",
                        example = "CONFIRMED")
                @NotBlank(message = "El resultado de la revision es obligatorio")
                String fraudResult,
        @Schema(description = "Origen de los fondos; opcional", example = "Cuenta bancaria")
                String source,
        @Schema(description = "Destino de los fondos; opcional", example = "Cuenta destino")
                String destination,
        @Schema(
                        description = "Motivo indicado por Fraud Service; opcional",
                        example = "Operacion confirmada como sospechosa")
                String reason) {}
