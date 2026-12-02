package com.bup.account.infrastructure.event;

import com.bup.account.config.AccountIntegrationTest;
import com.bup.account.support.database.DatabaseCleaner;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.util.UUID;
import java.util.concurrent.CompletableFuture;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@AccountIntegrationTest
class AccountOutboxIT {

    @Autowired KafkaTemplate<String, String> kafka;
    @Autowired JdbcTemplate jdbc;
    @Autowired AccountOutboxDispatcher dispatcher;
    @Autowired WebApplicationContext context;
    private MockMvc mvc;

    @Autowired DatabaseCleaner databaseCleaner;

    @BeforeEach
    void setup() {
        databaseCleaner.clean();
        mvc = MockMvcBuilders.webAppContextSetup(context).addFilters(context.getBean(org.springframework.security.web.FilterChainProxy.class)).build();
    }

    @Test
    void brokerFailureKeepsEventAndSuccessfulRetryMarksItPublished() throws Exception {
        UUID user = UUID.randomUUID();
        UUID account = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO accounts (id, user_id, owner_full_name, status, opened_at, created_at, updated_at)
                VALUES (?, ?, 'Owner', 'ACTIVE', now(), now(), now())
                """, account, user);

        mvc.perform(patch("/accounts/{id}/status", account)
                        .with(com.bup.account.support.security.TestAuth.namedUser(user, "Owner")).header("X-User-Email", "owner@example.test")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"INACTIVE\",\"reason\":\"Pausa\"}"))
                .andExpect(status().isOk());

        UUID eventId = jdbc.queryForObject("SELECT id FROM account_event_outbox", UUID.class);
        String payload = jdbc.queryForObject("SELECT payload::text FROM account_event_outbox", String.class);
        assertThat(payload).contains(eventId.toString(), "\"userName\": \"Owner\"",
                "\"eventVersion\": 1");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM account_status_history", Long.class))
                .isEqualTo(1);

        when(kafka.send(anyString(), anyString(), anyString()))
                .thenReturn(CompletableFuture.failedFuture(new IllegalStateException("broker unavailable")))
                .thenReturn(CompletableFuture.completedFuture(null));
        dispatcher.deliver(eventId);
        assertThat(jdbc.queryForObject("SELECT attempt_count FROM account_event_outbox WHERE id = ?",
                Integer.class, eventId)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT published_at IS NULL FROM account_event_outbox WHERE id = ?",
                Boolean.class, eventId)).isTrue();

        jdbc.update("UPDATE account_event_outbox SET next_attempt_at = now() WHERE id = ?", eventId);
        dispatcher.deliver(eventId);
        assertThat(jdbc.queryForObject("SELECT published_at IS NOT NULL FROM account_event_outbox WHERE id = ?",
                Boolean.class, eventId)).isTrue();
    }
}
