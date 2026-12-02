package com.bup.account.infrastructure.event;

import com.bup.account.application.dto.TransferCompletedEvent;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class TransferEventsEventTest {
    @Mock JdbcAccountEventOutbox outbox;

    @Test
    void enqueuesCompletedTransferWithOperationCorrelation() {
        UUID eventId = UUID.randomUUID();
        UUID operationId = UUID.randomUUID();
        LocalDateTime date = LocalDateTime.of(2026, 10, 31, 10, 0);
        var event = TransferCompletedEvent.builder()
                .eventId(eventId).eventType("TRANSFER_COMPLETED").eventVersion(1)
                .operationId(operationId).userId(UUID.randomUUID())
                .email("owner@example.test").userName("Owner")
                .amount(new BigDecimal("10.0000")).currency("PEN")
                .source("11111111111111111111").destination("22222222222222222222")
                .date(date).build();
        new TransferEventsEvent(outbox).publishTransferCompleted(event);

        ArgumentCaptor<Object> payload = ArgumentCaptor.forClass(Object.class);
        verify(outbox).append(eq(eventId), eq("transfer.events"), eq("11111111111111111111"),
                eq("TRANSFER_COMPLETED"), eq(1), eq(operationId), eq(date), payload.capture());
        assertThat(payload.getValue()).isSameAs(event);
    }
}
