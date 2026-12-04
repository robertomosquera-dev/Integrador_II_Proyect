package com.bup.notification.unit.listener;

import static org.mockito.Mockito.*;

import com.bup.notification.listener.TransferEventsListener;
import com.bup.notification.provider.EventTestData;
import com.bup.notification.service.*;

import org.junit.jupiter.api.Test;

import tools.jackson.databind.ObjectMapper;

import java.util.*;

class TransferEventsListenerTest {
    @Test
    void persistsFullAccountContractAndUsesOperationDedupKey() {
        var inbox = mock(DeliveryInbox.class);
        var listener =
                new TransferEventsListener(new EventIntakeService(new ObjectMapper(), inbox));
        UUID user = UUID.randomUUID(), operation = UUID.randomUUID();
        String json = EventTestData.json(EventTestData.transfer(user, operation));
        listener.onTransferCompleted(json);
        verify(inbox)
                .accept(
                        "transfer:" + operation + ":" + user,
                        "TRANSFER_COMPLETED",
                        "transfer.events",
                        json,
                        user,
                        null,
                        null,
                        null,
                        false);
    }

    @Test
    void diagnosesWrongVersionAndMalformedPayload() {
        var inbox = mock(DeliveryInbox.class);
        var intake = new EventIntakeService(new ObjectMapper(), inbox);
        var event = EventTestData.transfer(UUID.randomUUID(), UUID.randomUUID());
        event.put("eventVersion", 99);
        for (String payload : List.of("null", "not-json", EventTestData.json(event)))
            intake.receive("transfer.events", "TRANSFER_COMPLETED", payload);
        verify(inbox, times(3))
                .reject(eq("transfer.events"), eq("TRANSFER_COMPLETED"), anyString(), anyString());
        verifyNoMoreInteractions(inbox);
    }
}
