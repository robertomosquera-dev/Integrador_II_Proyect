package com.bup.account.infrastructure.event;

import com.bup.account.application.dto.TransferCompletedEvent;
import com.bup.account.application.port.out.TransferEventPublisherPort;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * Encola la transferencia completada; el relay confirma su publicacion mas tarde.
 */
@Component
@RequiredArgsConstructor
public class TransferEventsEvent implements TransferEventPublisherPort {

    static final String TOPIC = "transfer.events";

    private final JdbcAccountEventOutbox outbox;

    @Override
    public void publishTransferCompleted(TransferCompletedEvent event) {
        outbox.append(event.eventId(), TOPIC, event.source(), event.eventType(),
                event.eventVersion(), event.operationId(), event.date(), event);
    }
}
