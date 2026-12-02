package com.bup.account.flow;

import com.bup.account.config.AccountIntegrationTest;
import com.bup.account.support.database.DatabaseCleaner;
import com.bup.account.support.security.TestAuth;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.web.FilterChainProxy;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import java.util.*;
import java.util.concurrent.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@AccountIntegrationTest
class AccountProvisioningIT {
    @Autowired WebApplicationContext context;
    @Autowired JdbcTemplate jdbc;
    @Autowired DatabaseCleaner cleaner;
    MockMvc mvc;
    final UUID user = UUID.fromString("00000000-0000-0000-0000-000000000031");
    @BeforeEach void setup() { cleaner.clean(); mvc=MockMvcBuilders.webAppContextSetup(context).addFilters(context.getBean(FilterChainProxy.class)).build(); }
    private int provision() throws Exception {
        return mvc.perform(put("/internal/accounts/{id}",user).header("X-Internal-Token",TestAuth.INTERNAL_TOKEN)
                .contentType("application/json").content("{\"ownerFullName\":\"Titular Prueba\",\"email\":\"owner@example.test\"}"))
                .andReturn().getResponse().getStatus();
    }
    @Test void creates_initial_account_once_and_preserves_closed_state() throws Exception {
        assertThat(provision()).isEqualTo(200); assertThat(provision()).isEqualTo(200);
        assertInitial();
        jdbc.update("UPDATE accounts SET status='CLOSED' WHERE user_id=?",user);
        jdbc.update("UPDATE products SET status='CLOSED'");
        assertThat(provision()).isEqualTo(200);
        assertThat(jdbc.queryForObject("SELECT status FROM accounts WHERE user_id=?",String.class,user)).isEqualTo("CLOSED");
        assertThat(jdbc.queryForObject("SELECT status FROM products",String.class)).isEqualTo("CLOSED");
        assertInitialCounts();
    }
    @Test void concurrent_requests_create_one_product_and_event() throws Exception {
        var ready=new CyclicBarrier(2);
        try(var pool=Executors.newFixedThreadPool(2)) {
            var a=pool.submit(()->{ready.await(5,TimeUnit.SECONDS);return provision();});
            var b=pool.submit(()->{ready.await(5,TimeUnit.SECONDS);return provision();});
            assertThat(a.get(15,TimeUnit.SECONDS)).isEqualTo(200); assertThat(b.get(15,TimeUnit.SECONDS)).isEqualTo(200);
        }
        assertInitial();
    }
    @Test void minimum_body_without_email_is_supported() throws Exception {
        mvc.perform(put("/internal/accounts/{id}",user).header("X-Internal-Token",TestAuth.INTERNAL_TOKEN)
                .contentType("application/json").content("{\"ownerFullName\":\"Titular\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.userId").value(user.toString()));
        assertInitialCounts();
    }
    private void assertInitial() {
        assertInitialCounts();
        var p=jdbc.queryForMap("SELECT type, alias, balance, currency, status FROM products");
        assertThat(p.get("type")).isEqualTo("SAVINGS");assertThat(p.get("alias")).isEqualTo("Cuenta bancaria");
        assertThat((java.math.BigDecimal)p.get("balance")).isEqualByComparingTo("0");
        assertThat(p.get("currency")).isEqualTo("PEN");assertThat(p.get("status")).isEqualTo("ACTIVE");
    }
    private void assertInitialCounts() {
        for(String table:List.of("accounts","products","account_status_history","account_event_outbox"))
            assertThat(jdbc.queryForObject("SELECT count(*) FROM "+table,Long.class)).isEqualTo(1);
    }
}
