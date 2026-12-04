package com.bup.notification.config;

import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;

import java.lang.annotation.*;

@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@Inherited
@org.springframework.test.context.ActiveProfiles("test")
@SpringBootTest(
        properties = {
            "spring.kafka.listener.auto-startup=false",
            "notification.delivery.poll-ms=600000",
            "notification.internal-token=test-only",
            "resend.api-key=test-only"
        })
@Import(PostgreSqlTestConfiguration.class)
public @interface DatabaseIntegrationTest {}
