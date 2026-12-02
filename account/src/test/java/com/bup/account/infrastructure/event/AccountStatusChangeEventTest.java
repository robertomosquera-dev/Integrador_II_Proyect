package com.bup.account.infrastructure.event;

import com.bup.account.application.dto.AccountStatusChangedEvent;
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
class AccountStatusChangeEventTest {
    @Mock JdbcAccountEventOutbox outbox;

    @Test
    void enqueuesTheCompleteFactWithoutSendingToKafka() {
        UUID eventId = UUID.randomUUID();
        UUID accountId = UUID.randomUUID();
        LocalDateTime date = LocalDateTime.of(2026, 10, 31, 10, 0);
        var event = AccountStatusChangedEvent.builder()
                .eventId(eventId).eventType("ACCOUNT_STATUS_CHANGED").eventVersion(1)
                .accountId(accountId).userId(UUID.randomUUID())
                .email("owner@example.test").userName("Owner")
                .previousStatus("ACTIVE").newStatus("INACTIVE")
                .date(date).reason("Pausa voluntaria").build();
        new AccountStatusChangeEvent(outbox).publishStatusChanged(event);

        ArgumentCaptor<Object> payload = ArgumentCaptor.forClass(Object.class);
        verify(outbox).append(eq(eventId), eq("account.status.changed"), eq("owner@example.test"),
                eq("ACCOUNT_STATUS_CHANGED"), eq(1), eq(accountId), eq(date), payload.capture());
        assertThat(payload.getValue()).isSameAs(event);
    }
}
