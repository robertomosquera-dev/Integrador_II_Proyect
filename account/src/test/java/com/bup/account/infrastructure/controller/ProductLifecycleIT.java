package com.bup.account.infrastructure.controller;

import com.bup.account.application.port.out.AccountEventPublisherPort;
import com.bup.account.application.port.out.TransferEventPublisherPort;
import com.bup.account.infrastructure.persistence.repository.SpringDataProductRepository;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.http.MediaType;
import org.springframework.kafka.core.KafkaAdmin;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = "ACCOUNT_ADMIN_TOKEN=test-admin-secret")
@Testcontainers
class ProductLifecycleIT {
    @Container
    @ServiceConnection
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine");

    @MockitoBean AccountEventPublisherPort accountEvents;
    @MockitoBean TransferEventPublisherPort transferEvents;
    @MockitoBean KafkaAdmin kafkaAdmin;

    @Autowired WebApplicationContext context;
    @Autowired SpringDataProductRepository products;

    private MockMvc mvc;

    @BeforeEach
    void setup() {
        mvc = MockMvcBuilders.webAppContextSetup(context)
                .defaultRequest(get("/").header("X-User-Email", "owner@example.test")
                        .header("X-User-Full-Name", "Owner Test"))
                .build();
    }

    private UUID openAccount() throws Exception {
        UUID user = UUID.randomUUID();
        mvc.perform(post("/accounts").header("X-User-Id", user)).andExpect(status().isCreated());
        return user;
    }

    private UUID initialProduct(UUID user) {
        return products.findByAccount_UserId(user).getFirst().getId();
    }

    private int createProduct(UUID user) throws Exception {
        return mvc.perform(post("/products").header("X-User-Id", user)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"type\":\"SAVINGS\",\"alias\":\"Extra\"}"))
                .andReturn().getResponse().getStatus();
    }

    private int changeStatus(UUID user, UUID product, String target) throws Exception {
        return mvc.perform(patch("/products/{id}/status", product).header("X-User-Id", user)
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
                        .header("X-Admin-Token", "test-admin-secret")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"amount\":1}"))
                .andExpect(status().isOk());
        assertThat(changeStatus(user, source, "CLOSED")).isEqualTo(409);

        var from = products.findById(source).orElseThrow();
        var to = products.findById(destination).orElseThrow();
        mvc.perform(post("/transfers").header("X-User-Id", user)
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"productAccountNumber\":\"" + from.getCardNumber()
                                + "\",\"destinationCip\":\"" + to.getCip()
                                + "\",\"destinationAccountNumber\":\"" + to.getCardNumber()
                                + "\",\"amount\":1}"))
                .andExpect(status().isOk());

        assertThat(changeStatus(user, source, "CLOSED")).isEqualTo(200);
        assertThat(changeStatus(user, source, "ACTIVE")).isEqualTo(409);
        mvc.perform(get("/products/{id}/movements", source).header("X-User-Id", user))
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
            assertThat(new int[]{first.get(), second.get()}).containsExactlyInAnyOrder(201, 409);
        }
        assertThat(products.findByAccount_UserId(user).stream()
                .filter(p -> p.getStatus().name().equals("ACTIVE"))).hasSize(3);
    }
}
