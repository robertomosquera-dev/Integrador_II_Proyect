package com.bup.notification.dto;

import lombok.Builder;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * Contrato del evento {@code account.status.changed} que publica Account Service.
 *
 * <p>Lectura tolerante: los campos que no estan aqui se ignoran, de modo que Account puede anadir
 * datos al evento sin romper este consumidor. Los estados llegan como texto porque la maquina de
 * estados pertenece a Account Service y no se exporta.
 *
 * <p>{@code previousStatus} es nulo en la apertura de la cuenta, que no tiene estado anterior.
 */
@Builder
public record AccountStatusChangedEvent(
        String email,
        String userName,
        String previousStatus,
        String newStatus,
        LocalDateTime date,
        String reason,
        UUID eventId) {}
