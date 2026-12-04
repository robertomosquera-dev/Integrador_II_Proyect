package com.bup.notification.integration;

import static org.junit.jupiter.api.Assertions.*;

import com.bup.notification.config.*;
import com.bup.notification.provider.EventTestData;

import org.apache.kafka.clients.producer.*;
import org.apache.kafka.common.serialization.StringSerializer;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.*;

import java.time.*;
import java.util.*;
import java.util.concurrent.TimeUnit;

@org.springframework.test.context.ActiveProfiles("test")
@SpringBootTest(
        properties = {
            "notification.delivery.poll-ms=600000",
            "resend.api-key=test-only",
            "notification.internal-token=test-only"
        })
@Import({PostgreSqlTestConfiguration.class, KafkaTestConfiguration.class})
class KafkaPersistenceIT {
    @Autowired JdbcTemplate jdbc;

    @DynamicPropertySource
    static void broker(DynamicPropertyRegistry registry) {
        registry.add(
                "spring.kafka.bootstrap-servers",
                KafkaTestConfiguration.BROKER::getBootstrapServers);
    }

    @BeforeEach
    void clean() {
        DatabaseCleanup.clear(jdbc);
    }

    org.apache.kafka.clients.producer.RecordMetadata send(String body) throws Exception {
        try (var producer =
                new KafkaProducer<String, String>(
                        Map.of(
                                "bootstrap.servers",
                                KafkaTestConfiguration.BROKER.getBootstrapServers(),
                                "key.serializer",
                                StringSerializer.class,
                                "value.serializer",
                                StringSerializer.class,
                                "acks",
                                "all"))) {
            return producer.send(new ProducerRecord<>("transfer.events", "test", body))
                    .get(15, TimeUnit.SECONDS);
        }
    }

    void await(int count) throws Exception {
        long until = System.nanoTime() + Duration.ofSeconds(25).toNanos();
        while (System.nanoTime() < until) {
            if (jdbc.queryForObject("select count(*) from notification_delivery", Integer.class)
                    == count) return;
            Thread.sleep(100);
        }
        assertEquals(
                count,
                jdbc.queryForObject("select count(*) from notification_delivery", Integer.class));
    }

    void awaitOffset(org.apache.kafka.clients.producer.RecordMetadata record) throws Exception {
        try (var admin =
                org.apache.kafka.clients.admin.AdminClient.create(
                        Map.of(
                                "bootstrap.servers",
                                KafkaTestConfiguration.BROKER.getBootstrapServers()))) {
            long until = System.nanoTime() + Duration.ofSeconds(25).toNanos();
            while (System.nanoTime() < until) {
                var offsets =
                        admin.listConsumerGroupOffsets("notification")
                                .partitionsToOffsetAndMetadata()
                                .get(10, TimeUnit.SECONDS);
                var committed =
                        offsets.get(
                                new org.apache.kafka.common.TopicPartition(
                                        record.topic(), record.partition()));
                if (committed != null && committed.offset() > record.offset()) return;
                Thread.sleep(100);
            }
            fail("No durable consumer acknowledgement");
        }
    }

    @Test
    void realBrokerPersistsAndTransportReplayDoesNotDuplicate() throws Exception {
        var event = EventTestData.transfer(UUID.randomUUID(), UUID.randomUUID());
        String body = EventTestData.json(event);
        send(body);
        await(1);
        var last = send(body);
        awaitOffset(last);
        assertEquals(
                1,
                jdbc.queryForObject("select count(*) from notification_delivery", Integer.class));
    }

    @Test
    void databaseFailureIsRetriedInsteadOfAcknowledged() throws Exception {
        jdbc.execute(
                "alter table notification_delivery add constraint unavailable check(false) NOT"
                    + " VALID");
        try {
            send(EventTestData.json(EventTestData.transfer(UUID.randomUUID(), UUID.randomUUID())));
            Thread.sleep(1500);
            assertEquals(
                    0,
                    jdbc.queryForObject(
                            "select count(*) from notification_delivery", Integer.class));
        } finally {
            jdbc.execute("alter table notification_delivery drop constraint unavailable");
        }
        await(1);
    }
}
