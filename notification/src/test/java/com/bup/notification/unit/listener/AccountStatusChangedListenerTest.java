package com.bup.notification.unit.listener;

import static org.mockito.Mockito.*;

import com.bup.notification.provider.EventTestData;
import com.bup.notification.service.*;

import org.junit.jupiter.api.Test;

import tools.jackson.databind.ObjectMapper;

import java.util.*;

class AccountStatusChangedListenerTest {
    @Test
    void openingIsPersistedButSuppressed() {
        var inbox = mock(DeliveryInbox.class);
        var intake = new EventIntakeService(new ObjectMapper(), inbox);
        UUID user = UUID.randomUUID(), eventId = UUID.randomUUID();
        var event = EventTestData.transfer(user, UUID.randomUUID());
        event.put("eventId", eventId.toString());
        event.put("accountId", UUID.randomUUID().toString());
        event.put("eventType", "ACCOUNT_STATUS_CHANGED");
        event.put("newStatus", "ACTIVE");
        String payload = EventTestData.json(event);
        intake.receive("account.status.changed", "ACCOUNT_STATUS_CHANGED", payload);
        verify(inbox)
                .accept(
                        "event:" + eventId + ":" + user,
                        "ACCOUNT_STATUS_CHANGED",
                        "account.status.changed",
                        payload,
                        user,
                        null,
                        null,
                        null,
                        true);
    }

    @Test
    void nullAndMissingContractAreDiagnostic() {
        var inbox = mock(DeliveryInbox.class);
        var intake = new EventIntakeService(new ObjectMapper(), inbox);
        intake.receive("account.status.changed", "ACCOUNT_STATUS_CHANGED", "null");
        intake.receive("account.status.changed", "ACCOUNT_STATUS_CHANGED", "{}");
        verify(inbox, times(2))
                .reject(
                        eq("account.status.changed"),
                        eq("ACCOUNT_STATUS_CHANGED"),
                        anyString(),
                        anyString());
    }
}
