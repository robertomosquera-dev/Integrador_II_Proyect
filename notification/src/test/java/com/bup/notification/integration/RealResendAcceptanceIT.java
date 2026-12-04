package com.bup.notification.integration;

import com.bup.notification.client.EmailService;

import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import tools.jackson.databind.ObjectMapper;

import java.net.URI;
import java.time.Duration;
import java.util.UUID;

/** Opt-in only. One technical email, never a fixture user's address or a temporary code. */
@EnabledIfEnvironmentVariable(named = "NOTIFICATION_ALLOW_REAL_EMAIL", matches = "1")
class RealResendAcceptanceIT {
    @Test
    void oneAuthorizedTestRecipientIsAccepted() {
        String key = System.getenv("RESEND_API_KEY"),
                from = System.getenv("RESEND_FROM_EMAIL"),
                to = System.getenv("NOTIFICATION_TEST_RECIPIENT");
        Assumptions.assumeTrue(
                key != null
                        && !key.isBlank()
                        && from != null
                        && !from.isBlank()
                        && to != null
                        && !to.isBlank(),
                "Real provider credentials or authorized test recipient missing");
        var client =
                new EmailService(
                        new ObjectMapper(),
                        key,
                        from,
                        URI.create("https://api.resend.com/emails"),
                        Duration.ofSeconds(10));
        String id =
                client.sendEmail(
                        to,
                        "Prueba técnica de integración",
                        "<p>Validación técnica de aceptación del proveedor. No contiene datos de"
                            + " clientes.</p>",
                        UUID.randomUUID().toString());
        Assertions.assertFalse(id.isBlank());
        System.out.println(
                "Resend accepted technical delivery id=" + id + "; inbox reception NOT verified");
    }
}
