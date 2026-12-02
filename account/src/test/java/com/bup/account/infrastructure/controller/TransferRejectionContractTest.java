package com.bup.account.infrastructure.controller;

import com.bup.account.application.exception.TransferRejectionException;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class TransferRejectionContractTest {
    @Test
    void exposesStableMachineReadableCode() {
        var response = new GlobalExceptionHandler().handleTransferRejection(
                new TransferRejectionException("INSUFFICIENT_FUNDS", "Saldo insuficiente"));

        assertThat(response.getStatusCode().value()).isEqualTo(409);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().code()).isEqualTo("INSUFFICIENT_FUNDS");
    }
}
