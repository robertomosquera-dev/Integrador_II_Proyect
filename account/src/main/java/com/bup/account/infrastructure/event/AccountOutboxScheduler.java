package com.bup.account.infrastructure.event;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import lombok.RequiredArgsConstructor;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;

@Component
@RequiredArgsConstructor
@ConditionalOnProperty(prefix = "account.outbox", name = "dispatch-enabled", havingValue = "true", matchIfMissing = true)
public class AccountOutboxScheduler {
    private final JdbcAccountEventOutbox outbox;
    private final AccountOutboxDispatcher dispatcher;

    @Scheduled(fixedDelayString = "${account.outbox.poll-ms:2000}",
            initialDelayString = "${account.outbox.poll-ms:2000}")
    public void publishDue() {
        outbox.dueIds(25).forEach(dispatcher::deliver);
    }

    @Scheduled(fixedDelayString = "${account.outbox.retention-poll-ms:3600000}",
            initialDelayString = "${account.outbox.retention-poll-ms:3600000}")
    public void purgePublished() {
        outbox.deletePublishedBefore(Instant.now().minus(30, ChronoUnit.DAYS));
    }
}
