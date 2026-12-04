package com.bup.notification.unit.config;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.core.env.Profiles;

/** Loads configuration data only: no datasource, Kafka listeners, dispatcher or provider client. */
class DevelopmentProfileTest {
    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withInitializer(new ConfigDataApplicationContextInitializer());

    @Test void noExplicitProfileUsesCompleteDevelopmentDefaults() {
        runner.withPropertyValues("spring.profiles.active=", "resend.api-key=test-only").run(context -> {
            var env=context.getEnvironment();
            assertTrue(env.acceptsProfiles(Profiles.of("dev")));
            assertEquals("8086",env.getProperty("server.port"));
            assertEquals("jdbc:postgresql://localhost:5432/notification_service",env.getProperty("spring.datasource.url"));
            assertEquals("root",env.getProperty("spring.datasource.username"));
            assertTrue(env.getProperty("spring.datasource.password", "").length()>0);
            assertTrue(env.getProperty("notification.internal-token", "").length()>0);
            assertEquals("https://api.resend.com/emails",env.getProperty("resend.url"));
        });
    }

    @Test void explicitTestProfileUsesOnlyTheSimulatedBoundary() {
        runner.withPropertyValues("spring.profiles.active=test").run(context -> {
            var env=context.getEnvironment();
            assertFalse(env.acceptsProfiles(Profiles.of("dev")));
            assertEquals("test-only",env.getProperty("resend.api-key"));
            assertEquals("http://127.0.0.1:1/emails",env.getProperty("resend.url"));
            assertNull(env.getProperty("spring.datasource.url"));
        });
    }
}
