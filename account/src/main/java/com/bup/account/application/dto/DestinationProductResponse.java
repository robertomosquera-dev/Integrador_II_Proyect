package com.bup.account.application.dto;

import lombok.Builder;

/** Informacion no sensible para confirmar el destinatario de una transferencia por CIP. */
@Builder
public record DestinationProductResponse(
        String cip,
        String destinationAccountNumber,
        String ownerFullName
) {
}
