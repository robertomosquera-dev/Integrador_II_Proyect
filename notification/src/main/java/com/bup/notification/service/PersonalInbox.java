package com.bup.notification.service;

import com.bup.notification.dto.PersonalNotification;
import com.bup.notification.dto.PersonalNotificationPage;
import com.bup.notification.realtime.PrivateStompChannel;
import com.bup.notification.repository.PersonalInboxRepository;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;

@Service
public class PersonalInbox {
    private final PersonalInboxRepository storage;
    private final PrivateStompChannel channel;

    public PersonalInbox(PersonalInboxRepository storage, PrivateStompChannel channel) {
        this.storage = storage;
        this.channel = channel;
    }

    public void receive(UUID owner, String key, PersonalNotification.Type type, String title, String message,
                        UUID operation, UUID product) {
        var notice = new PersonalNotification(UUID.randomUUID(), type, title, message, operation, product, Instant.now(), null);
        if (storage.insert(owner, key, notice)) {
            // The repository commits independently before any attempt to use the ephemeral channel.
            channel.publish(owner, new Created(notice.id(), "NOTIFICATION_CREATED", 1, notice.createdAt(), notice));
        }
    }

    public PersonalNotificationPage page(UUID owner, int page, int size) {
        return storage.page(owner, page, size);
    }

    public Optional<PersonalNotification> markRead(UUID owner, UUID id) {
        return storage.markRead(owner, id);
    }

    public record Created(UUID eventId, String eventType, int eventVersion, Instant occurredAt,
                          PersonalNotification data) {}
}
