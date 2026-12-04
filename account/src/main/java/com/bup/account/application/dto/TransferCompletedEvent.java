package com.bup.account.application.dto;

import lombok.Builder;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;

/**
 * Contrato del evento {@code transfer.events}. Los nombres y tipos son exactamente los que espera
 * el consumidor de Notification Service.
 * <p>
 * {@code source} y {@code destination} son los CIP de los productos implicados: son
 * los datos informativos que el usuario reconoce en el correo, no identificadores internos.
 */
@Builder
public record TransferCompletedEvent(
        String email,
        String userName,
        BigDecimal amount,
        String currency,
        LocalDateTime date,
        String source,
        String destination,
        UUID eventId,
        String eventType,
        int eventVersion,
        UUID operationId,
        UUID userId,
        java.time.Instant occurredAt,
        UUID correlationId
) {
}
