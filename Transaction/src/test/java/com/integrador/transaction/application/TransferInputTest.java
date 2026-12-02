package com.integrador.transaction.application;

import static org.junit.jupiter.api.Assertions.*;
import java.math.BigDecimal;
import org.junit.jupiter.api.Test;

class TransferInputTest {
    @Test void comparesNumericAmountAndFullContent() {
        TransferInput input = input("10.0", "one");
        assertTrue(input.sameContent(input("10.00", "one")));
        assertFalse(input.sameContent(input("10", "two")));
        assertFalse(input.sameContent(input("11", "one")));
    }
    private TransferInput input(String amount, String description) {
        return new TransferInput("1111111111111111","22222222222222222222","3333333333333333",
                new BigDecimal(amount),"PEN",description);
    }
}
