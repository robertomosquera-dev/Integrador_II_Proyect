package com.bup.notification.config;

import org.apache.kafka.clients.admin.NewTopic;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.testcontainers.kafka.KafkaContainer;

@TestConfiguration(proxyBeanMethods = false)
public class KafkaTestConfiguration {
    public static final KafkaContainer BROKER = new KafkaContainer("apache/kafka:3.7.0");

    static {
        BROKER.start();
    }

    @Bean(destroyMethod = "stop")
    KafkaContainer kafka() {
        return BROKER;
    }

    @Bean
    NewTopic transferTopic() {
        return new NewTopic("transfer.events", 1, (short) 1);
    }

    @Bean
    NewTopic statusTopic() {
        return new NewTopic("account.status.changed", 1, (short) 1);
    }

    @Bean
    NewTopic codeTopic() {
        return new NewTopic("user.verification.requested", 1, (short) 1);
    }

    @Bean
    NewTopic lifecycleTopic() {
        return new NewTopic("user.lifecycle.events", 1, (short) 1);
    }
}
