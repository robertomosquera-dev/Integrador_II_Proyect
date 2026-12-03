package com.integrador.transaction.provider;

import com.integrador.transaction.dto.TransferInput;

import java.math.BigDecimal;

public final class TransferTestData {
    private TransferTestData() {}

    public static TransferInput input(String amount, String description) {
        return new TransferInput(
                "1111111111111111",
                "33333333333333333333",
                "2222222222222222",
                new BigDecimal(amount),
                "PEN",
                description);
    }

    public static com.integrador.transaction.dto.RecentRecipientProjection recent(
            String cip, String number, java.time.Instant time) {
        return new com.integrador.transaction.dto.RecentRecipientProjection() {
            public String getDestinationCip() { return cip; }
            public String getDestinationAccountNumber() { return number; }
            public java.time.Instant getLastTransferAt() { return time; }
        };
    }
}
