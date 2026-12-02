package com.bup.account.flow;

import com.bup.account.application.port.out.ProductRepositoryPort;
import com.bup.account.config.AccountIntegrationTest;
import com.bup.account.domain.model.Product;
import com.bup.account.support.database.DatabaseCleaner;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Internal fault injection; event publishers and the outbox remain real. */
@AccountIntegrationTest
class AccountOpeningFailureInjectionIT {
    @MockitoBean ProductRepositoryPort products;
    @Autowired JdbcTemplate jdbc;
    @Autowired WebApplicationContext context;
    @Autowired DatabaseCleaner databaseCleaner;
    private MockMvc mvc;

    @BeforeEach
    void setup() {
        databaseCleaner.clean();
        mvc = MockMvcBuilders.webAppContextSetup(context).addFilters(context.getBean(org.springframework.security.web.FilterChainProxy.class)).build();
    }

    @Test
    void accountHistoryAndOutboxRollBackTogether() throws Exception {
        UUID user = UUID.randomUUID();
        long historyBefore = jdbc.queryForObject("SELECT count(*) FROM account_status_history", Long.class);
        long outboxBefore = jdbc.queryForObject("SELECT count(*) FROM account_event_outbox", Long.class);
        when(products.create(any(Product.class)))
                .thenThrow(new IllegalStateException("Product creation failed"));

        mvc.perform(post("/accounts").with(com.bup.account.support.security.TestAuth.user(user))
                        .header("X-User-Email", "owner@example.test")
                        .header("X-User-Full-Name", "Owner"))
                .andExpect(status().isConflict());

        assertThat(jdbc.queryForObject("SELECT count(*) FROM accounts WHERE user_id = ?", Long.class, user))
                .isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM account_status_history", Long.class))
                .isEqualTo(historyBefore);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM account_event_outbox", Long.class))
                .isEqualTo(outboxBefore);
    }

}
