package com.bup.notification.config;

import org.springframework.boot.kafka.autoconfigure.KafkaProperties;
import org.springframework.context.annotation.*;
import org.springframework.kafka.config.ConcurrentKafkaListenerContainerFactory;
import org.springframework.kafka.core.*;
import org.springframework.kafka.listener.*;
import org.springframework.util.backoff.FixedBackOff;

@Configuration
public class KafkaConsumerConfig {
    @Bean
    public ConsumerFactory<String, String> consumerFactory(KafkaProperties properties) {
        var config = properties.buildConsumerProperties();
        config.put("enable.auto.commit", false);
        return new DefaultKafkaConsumerFactory<>(config);
    }

    @Bean
    public ConcurrentKafkaListenerContainerFactory<String, String> kafkaListenerContainerFactory(
            ConsumerFactory<String, String> consumers) {
        var factory = new ConcurrentKafkaListenerContainerFactory<String, String>();
        factory.setConsumerFactory(consumers);
        factory.getContainerProperties().setAckMode(ContainerProperties.AckMode.RECORD);
        var errors =
                new DefaultErrorHandler(new FixedBackOff(1000L, FixedBackOff.UNLIMITED_ATTEMPTS));
        errors.setRetryListeners(
                (record, error, attempt) ->
                        org.slf4j.LoggerFactory.getLogger("notification.delivery.retry")
                                .warn(
                                        "Persistence retry topic={} partition={} offset={}"
                                            + " attempt={} type={}",
                                        record.topic(),
                                        record.partition(),
                                        record.offset(),
                                        attempt,
                                        error.getClass().getSimpleName()));
        errors.setAckAfterHandle(false);
        factory.setCommonErrorHandler(errors);
        return factory;
    }
}
