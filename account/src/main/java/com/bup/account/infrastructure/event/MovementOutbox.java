package com.bup.account.infrastructure.event;

import java.time.Instant;
import java.util.UUID;
import com.bup.account.domain.model.ProductMovement;
import org.springframework.stereotype.Component;

@Component
public class MovementOutbox {
    private final JdbcAccountEventOutbox outbox;

    public MovementOutbox(JdbcAccountEventOutbox outbox) {
        this.outbox = outbox;
    }

    public void append(ProductMovement movement) {
        var product = movement.getProduct();
        var event = new ProductMovementCreated(UUID.randomUUID(), ProductMovementCreated.TYPE, 1,
                Instant.now(), product.getAccount().getUserId(), product.getId(), movement.getId(),
                movement.getOperationId(), movement.getOperationType(), movement.getDirection().name(),
                movement.getAmount().toPlainString(), product.getCurrency(), movement.getBalanceAfter().toPlainString(),
                movement.getCounterpartyCip(), movement.getDescription());
        outbox.append(event.eventId(), ProductMovementCreated.TOPIC, event.ownerUserId().toString(),
                event.eventType(), 1, event.operationId(), movement.getCreatedAt(), event);
    }
}
