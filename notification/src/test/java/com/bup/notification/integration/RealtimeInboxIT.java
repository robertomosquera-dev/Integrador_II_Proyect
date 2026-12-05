package com.bup.notification.integration;

import static org.junit.jupiter.api.Assertions.*;

import com.bup.notification.config.DatabaseIntegrationTest;
import com.bup.notification.dto.PersonalNotification;
import com.bup.notification.repository.PersonalInboxRepository;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

@DatabaseIntegrationTest
class RealtimeInboxIT {
    @Autowired PersonalInboxRepository inbox;

    @Test
    void logicalIdentityAndReadStateAreIsolatedByOwner() {
        UUID owner = UUID.randomUUID(), other = UUID.randomUUID();
        String logicalKey = "movement:" + UUID.randomUUID() + ":" + owner;
        Instant now = Instant.parse("2026-12-05T10:00:00Z");
        var first = notice(UUID.fromString("00000000-0000-0000-0000-000000000001"), now);
        var second = notice(UUID.fromString("00000000-0000-0000-0000-000000000002"), now);

        assertTrue(inbox.insert(owner, logicalKey, first));
        assertFalse(inbox.insert(owner, logicalKey, notice(UUID.randomUUID(), now)));
        assertTrue(inbox.insert(owner, logicalKey + ":next", second));
        assertTrue(inbox.insert(other, logicalKey + ":other", notice(UUID.randomUUID(), now.plusSeconds(1))));
        var firstPage = inbox.page(owner, 0, 1);
        assertEquals(List.of(second), firstPage.content());
        assertEquals(2, firstPage.totalElements());
        assertEquals(List.of(first), inbox.page(owner, 1, 1).content());

        assertTrue(inbox.markRead(other, first.id()).isEmpty());
        var read = inbox.markRead(owner, first.id()).orElseThrow();
        assertNotNull(read.readAt());
        assertEquals(read, inbox.markRead(owner, first.id()).orElseThrow());
    }

    private PersonalNotification notice(UUID id, Instant time) {
        return new PersonalNotification(id, PersonalNotification.Type.MOVEMENT_CREDITED, "Ingreso",
                "Movimiento confirmado", UUID.randomUUID(), UUID.randomUUID(), time, null);
    }
}
