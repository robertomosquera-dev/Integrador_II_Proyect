package com.integrador.transaction.unit.service;

import static com.integrador.transaction.provider.TransferTestData.input;

import static org.junit.jupiter.api.Assertions.*;

import com.integrador.transaction.dto.TransferInput;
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
