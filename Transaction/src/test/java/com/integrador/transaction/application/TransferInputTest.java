package com.integrador.transaction.application;

import static com.integrador.transaction.support.data.TransferTestData.input;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class TransferInputTest {
    @Test
    void comparesNumericAmountAndFullContent() {
        TransferInput input = input("10.0", "one");
        assertTrue(input.sameContent(input("10.00", "one")));
        assertFalse(input.sameContent(input("10", "two")));
        assertFalse(input.sameContent(input("11", "one")));
    }
}
