package com.bup.account.flow;

import com.bup.account.config.AccountIntegrationTest;
import com.bup.account.infrastructure.persistence.repository.SpringDataProductRepository;
import com.bup.account.support.database.DatabaseCleaner;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@AccountIntegrationTest
class ProductLifecycleFlowIT {

    @Autowired WebApplicationContext context;
    @Autowired SpringDataProductRepository products;

    private MockMvc mvc;

    @Autowired
    private DatabaseCleaner databaseCleaner;

    @BeforeEach
    void setup() {
        databaseCleaner.clean();
        mvc = MockMvcBuilders.webAppContextSetup(context).addFilters(context.getBean(org.springframework.security.web.FilterChainProxy.class))
                .defaultRequest(get("/").header("X-User-Email", "owner@example.test")
                        .header("X-User-Full-Name", "Owner Test"))
                .build();
    }

    private UUID openAccount() throws Exception {
        UUID user = UUID.randomUUID();
        mvc.perform(post("/accounts").with(com.bup.account.support.security.TestAuth.user(user))).andExpect(status().isCreated());
        return user;
    }

    private UUID initialProduct(UUID user) {
        return products.findByAccount_UserId(user).getFirst().getId();
    }

    private int createProduct(UUID user) throws Exception {
        return mvc.perform(post("/products").with(com.bup.account.support.security.TestAuth.user(user))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"type\":\"SAVINGS\",\"alias\":\"Extra\"}"))
                .andReturn().getResponse().getStatus();
    }

    private int changeStatus(UUID user, UUID product, String target) throws Exception {
        return mvc.perform(patch("/products/{id}/status", product).with(com.bup.account.support.security.TestAuth.user(user))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"" + target + "\"}"))
                .andReturn().getResponse().getStatus();
    }

    @Test
    void pauseReactivateAndCloseKeepMovements() throws Exception {
        UUID user = openAccount();
        UUID source = initialProduct(user);
        assertThat(createProduct(user)).isEqualTo(201);
        UUID destination = products.findByAccount_UserId(user).stream()
                .filter(p -> !p.getId().equals(source)).findFirst().orElseThrow().getId();

        assertThat(changeStatus(user, source, "INACTIVE")).isEqualTo(200);
        assertThat(changeStatus(user, source, "ACTIVE")).isEqualTo(200);
        mvc.perform(post("/admin/products/{id}/credit", source)
                        .header("Authorization", "Bearer " + com.bup.account.support.security.TestAuth.token(com.bup.account.support.security.TestAuth.ADMIN, true))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"amount\":1}"))
                .andExpect(status().isOk());
        assertThat(changeStatus(user, source, "CLOSED")).isEqualTo(409);

        var from = products.findById(source).orElseThrow();
        var to = products.findById(destination).orElseThrow();
        mvc.perform(post("/transfers").with(com.bup.account.support.security.TestAuth.user(user))
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"productAccountNumber\":\"" + from.getCardNumber()
                                + "\",\"destinationCip\":\"" + to.getCip()
                                + "\",\"destinationAccountNumber\":\"" + to.getCardNumber()
                                + "\",\"amount\":1}"))
                .andExpect(status().isOk());

        assertThat(changeStatus(user, source, "CLOSED")).isEqualTo(200);
        assertThat(changeStatus(user, source, "ACTIVE")).isEqualTo(409);
        mvc.perform(get("/products/{id}/movements", source).with(com.bup.account.support.security.TestAuth.user(user)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(2));
    }

    @Test
    void concurrentCreationRespectsThreeActiveProducts() throws Exception {
        UUID user = openAccount();
        assertThat(createProduct(user)).isEqualTo(201);
        var start = new CountDownLatch(1);
        try (var executor = Executors.newFixedThreadPool(2)) {
            var first = executor.submit(() -> { start.await(); return createProduct(user); });
            var second = executor.submit(() -> { start.await(); return createProduct(user); });
            start.countDown();
            assertThat(new int[]{first.get(15, java.util.concurrent.TimeUnit.SECONDS), second.get(15, java.util.concurrent.TimeUnit.SECONDS)}).containsExactlyInAnyOrder(201, 409);
        }
        assertThat(products.findByAccount_UserId(user).stream()
                .filter(p -> p.getStatus().name().equals("ACTIVE"))).hasSize(3);
    }
}
