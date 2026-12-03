package com.integrador.transaction.dto;

import java.time.Instant;

/** Aggregated in PostgreSQL before any remote lookup. */
public interface RecentRecipientProjection {
    String getDestinationCip();
    String getDestinationAccountNumber();
    Instant getLastTransferAt();
}
