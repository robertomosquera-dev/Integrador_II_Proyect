package com.bup.account.infrastructure.event;

import com.bup.account.application.dto.AccountStatusChangedEvent;
import com.bup.account.application.port.out.AccountEventPublisherPort;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * Encola el hecho dentro de la transaccion de Account; el relay lo publicara en Kafka.
 */
@Component
@RequiredArgsConstructor
public class AccountStatusChangeEvent implements AccountEventPublisherPort {

    static final String TOPIC = "account.status.changed";

    private final JdbcAccountEventOutbox outbox;


    @Override
    public void publishStatusChanged(AccountStatusChangedEvent event) {
        outbox.append(event.eventId(), TOPIC, event.email() == null || event.email().isBlank() ? event.accountId().toString() : event.email(), event.eventType(),
                event.eventVersion(), event.accountId(), event.date(), event);
    }
}
