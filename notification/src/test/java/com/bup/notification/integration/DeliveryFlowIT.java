package com.bup.notification.integration;

import static org.junit.jupiter.api.Assertions.*;

import com.bup.notification.config.*;
import com.bup.notification.dto.QueuedDelivery;
import com.bup.notification.provider.EventTestData;
import com.bup.notification.service.*;

import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.Duration;
import java.util.*;

@DatabaseIntegrationTest
class DeliveryFlowIT {
    @Autowired JdbcTemplate jdbc;
    @Autowired EventIntakeService intake;
    @Autowired DeliveryTransactionService transactions;

    @BeforeEach
    void clean() {
        DatabaseCleanup.clear(jdbc);
    }

    void create(UUID user, UUID operation) {
        intake.receive(
                "transfer.events",
                "TRANSFER_COMPLETED",
                EventTestData.json(EventTestData.transfer(user, operation)));
    }

    @Test
    void logicalDuplicateWithDifferentEventIdIsOneDelivery() {
        UUID user = UUID.randomUUID(), op = UUID.randomUUID();
        create(user, op);
        create(user, op);
        assertEquals(
                1,
                jdbc.queryForObject("select count(*) from notification_delivery", Integer.class));
    }

    @Test
    void leaseRecoveryFencesOldWorkerAndPreservesProviderBody() {
        create(UUID.randomUUID(), UUID.randomUUID());
        var first = transactions.reserve(Duration.ofSeconds(30)).orElseThrow();
        assertTrue(
                transactions.freeze(
                        first, "test@example.test", "subject", "<p>html</p>", "stable-body"));
        assertTrue(transactions.reserve(Duration.ofSeconds(30)).isEmpty());
        jdbc.update("update notification_delivery set lease_until=now()-interval '1 second'");
        var second = transactions.reserve(Duration.ofSeconds(30)).orElseThrow();
        assertEquals(first.id(), second.id());
        assertNotEquals(first.leaseId(), second.leaseId());
        assertEquals("stable-body", second.providerPayload());
        assertFalse(transactions.finish(first, "SENT", "old", null, Duration.ZERO));
        assertTrue(transactions.finish(second, "SENT", "current", null, Duration.ZERO));
        assertEquals(
                "current",
                jdbc.queryForObject(
                        "select provider_message_id from notification_delivery", String.class));
    }

    @Test
    void invalidNullHasNoSensitivePayloadAndDoesNotSend() {
        intake.receive("transfer.events", "TRANSFER_COMPLETED", "null");
        assertEquals(
                "INVALID",
                jdbc.queryForObject("select status from notification_delivery", String.class));
        assertNull(
                jdbc.queryForObject(
                        "select source_payload::text from notification_delivery", String.class));
        assertTrue(transactions.reserve(Duration.ofSeconds(30)).isEmpty());
    }

    @Test
    void databaseFailurePropagatesRatherThanAcknowledging() {
        jdbc.execute(
                "alter table notification_delivery add constraint fail_insert check(false) NOT"
                        + " VALID");
        try {
            assertThrows(
                    org.springframework.dao.DataAccessException.class,
                    () -> create(UUID.randomUUID(), UUID.randomUUID()));
        } finally {
            jdbc.execute("alter table notification_delivery drop constraint fail_insert");
        }
    }

    @Test
    void contentPurgeKeepsDedupMetadata() {
        create(UUID.randomUUID(), UUID.randomUUID());
        jdbc.update(
                "update notification_delivery set status='SENT',created_at=now()-interval '31"
                        + " days',html='content'");
        transactions.purge();
        assertEquals(
                1,
                jdbc.queryForObject("select count(*) from notification_delivery", Integer.class));
        assertNull(
                jdbc.queryForObject(
                        "select source_payload::text from notification_delivery", String.class));
    }

    @Test
    void concurrentReservationsHaveDifferentOwners() throws Exception {
        for (int i = 0; i < 4; i++) create(UUID.randomUUID(), UUID.randomUUID());
        try (var pool = java.util.concurrent.Executors.newFixedThreadPool(4)) {
            var futures = new ArrayList<java.util.concurrent.Future<QueuedDelivery>>();
            for (int i = 0; i < 4; i++)
                futures.add(
                        pool.submit(
                                () -> transactions.reserve(Duration.ofSeconds(60)).orElseThrow()));
            var ids = new HashSet<UUID>();
            for (var result : futures)
                ids.add(result.get(10, java.util.concurrent.TimeUnit.SECONDS).id());
            assertEquals(4, ids.size());
        }
    }

    @Test
    void migrationPreservesFinancialDeduplicationForLegacyPendingRows() {
        UUID user = UUID.randomUUID(), operation = UUID.randomUUID();
        String payload = EventTestData.json(EventTestData.transfer(user, operation));
        for (String status : List.of("SENT", "PENDING", "PENDING"))
            jdbc.update(
                    "insert into"
                        + " notification_delivery(id,source_event_key,notification_type,source_topic,source_payload,status)"
                        + " values (?,?,'TRANSFER_COMPLETED','transfer.events',?::jsonb,?)",
                    UUID.randomUUID(),
                    UUID.randomUUID().toString(),
                    payload,
                    status);
        new org.springframework.jdbc.datasource.init.ResourceDatabasePopulator(
                        new org.springframework.core.io.ClassPathResource(
                                "db/migration/V3__legacy_metadata.sql"))
                .execute(Objects.requireNonNull(jdbc.getDataSource()));
        assertEquals(
                0,
                jdbc.queryForObject(
                        "select count(*) from notification_delivery where status='PENDING'",
                        Integer.class));
        create(user, operation);
        assertEquals(
                3,
                jdbc.queryForObject("select count(*) from notification_delivery", Integer.class));
        assertTrue(transactions.reserve(Duration.ofSeconds(30)).isEmpty());
    }
}
