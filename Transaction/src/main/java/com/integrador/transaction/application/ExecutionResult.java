package com.integrador.transaction.application;

import java.util.UUID;

public sealed interface ExecutionResult {
    record Confirmed(UUID operationId) implements ExecutionResult {}

    record Declined(TransferErrorCode code) implements ExecutionResult {}

    enum NotExecuted implements ExecutionResult {
        INSTANCE
    }

    enum Unknown implements ExecutionResult {
        INSTANCE
    }
}
