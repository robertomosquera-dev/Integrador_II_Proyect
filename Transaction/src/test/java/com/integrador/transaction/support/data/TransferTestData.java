package com.integrador.transaction.support.data;

import com.integrador.transaction.application.TransferInput;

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
}
