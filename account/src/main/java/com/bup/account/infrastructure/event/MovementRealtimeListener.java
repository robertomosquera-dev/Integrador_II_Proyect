package com.bup.account.infrastructure.event;

import com.bup.account.realtime.PrivateStompChannel;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

@Component
public class MovementRealtimeListener {
    private final ObjectMapper json;
    private final PrivateStompChannel channel;

    public MovementRealtimeListener(ObjectMapper json, PrivateStompChannel channel) {
        this.json = json;
        this.channel = channel;
    }

    @KafkaListener(topics = ProductMovementCreated.TOPIC, groupId = "${ACCOUNT_MOVEMENT_GROUP:account-movements-ws}",
            autoStartup = "${ACCOUNT_MOVEMENT_LISTENER_ENABLED:true}",
            properties = {"auto.offset.reset=earliest","key.deserializer=org.apache.kafka.common.serialization.StringDeserializer",
                    "value.deserializer=org.apache.kafka.common.serialization.StringDeserializer"})
    public void onMovement(String payload) {
        ProductMovementCreated event;
        try {
            event = json.readValue(payload, ProductMovementCreated.class);
        } catch (JacksonException invalid) {
            return;
        }
        if (event != null && event.eventVersion() == 1 && ProductMovementCreated.TYPE.equals(event.eventType())
                && event.ownerUserId() != null && event.productId() != null && event.movementId() != null) {
            channel.publish(event.ownerUserId(), event.productId(), event.publicEvent());
        }
    }
}
