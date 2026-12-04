package com.bup.account.config;

import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.kafka.core.KafkaAdmin;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.lang.annotation.ElementType;
import java.lang.annotation.Inherited;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/** Shared application context; only the external Kafka boundary is replaced. */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@Inherited
@org.springframework.test.context.ActiveProfiles("test")
@SpringBootTest(properties = {
        "spring.flyway.enabled=true",
        "spring.jpa.hibernate.ddl-auto=validate",
        "account.sandbox-credit.enabled=true"
})
@Import({PostgreSqlTestConfiguration.class, com.bup.account.support.security.TestSecurityConfiguration.class})
@MockitoBean(types = {KafkaAdmin.class, KafkaTemplate.class})
public @interface AccountIntegrationTest {
}
