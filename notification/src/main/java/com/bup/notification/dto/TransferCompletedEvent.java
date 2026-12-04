package com.bup.notification.dto;

import lombok.Builder;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;

/**
 * Contrato del evento {@code transfer.events} que publica Account Service.
 *
 * <p>Lectura tolerante: los campos que no estan aqui se ignoran, de modo que Account puede anadir
 * datos al evento sin romper este consumidor.
 *
 * <p>{@code source} y {@code destination} son los CIP de los productos implicados, tal como los
 * muestra el correo.
 *
 * <p>{@code eventType} distingue el contrato cuando el topic transporte mas de un evento de
 * transferencia. Los productores actuales lo envían explícitamente; la validación de versión y
 * metadatos se realiza en EventIntakeService.
 */
@Builder
public record TransferCompletedEvent(
        String eventType,
        String email,
        String userName,
        BigDecimal amount,
        String currency,
        LocalDateTime date,
        String source,
        String destination,
        UUID eventId) {}
