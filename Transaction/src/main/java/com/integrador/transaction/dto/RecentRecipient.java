package com.integrador.transaction.dto;

import java.time.Instant;

public record RecentRecipient(
        String destinationCip,
        String destinationAccountNumber,
        String ownerFullName,
        Instant lastTransferAt,
        boolean available) {}
