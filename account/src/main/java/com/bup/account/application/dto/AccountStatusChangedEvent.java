package com.bup.account.application.dto;

import lombok.Builder;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * Contrato del evento {@code account.status.changed}. Los nombres y tipos son exactamente los
 * que espera el consumidor de Notification Service, por eso los estados viajan como texto: la
 * maquina de estados pertenece a este servicio y no se exporta.
 * <p>
 * {@code previousStatus} es nulo en la apertura de la cuenta, que no tiene estado anterior.
 */
@Builder
public record AccountStatusChangedEvent(
        String email,
        String userName,
        String previousStatus,
        String newStatus,
        LocalDateTime date,
        String reason,
        UUID eventId,
        String eventType,
        int eventVersion,
        UUID accountId,
        UUID userId,
        java.time.Instant occurredAt,
        UUID correlationId
) {
}
