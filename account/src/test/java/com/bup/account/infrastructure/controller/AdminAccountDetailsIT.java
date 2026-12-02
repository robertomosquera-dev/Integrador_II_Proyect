package com.bup.account.infrastructure.controller;

import com.bup.account.application.port.out.AccountEventPublisherPort;
import com.bup.account.application.port.out.TransferEventPublisherPort;
import com.bup.account.domain.model.AccountStatus;
import com.bup.account.infrastructure.persistence.repository.SpringDataAccountRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.http.MediaType;
import org.springframework.kafka.core.KafkaAdmin;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = "ACCOUNT_ADMIN_TOKEN=test-admin-secret")
@Testcontainers
class AdminAccountDetailsIT {

    @Container
    @ServiceConnection
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine");

    @DynamicPropertySource
    static void schemaFromEntities(DynamicPropertyRegistry registry) {
        registry.add("spring.flyway.enabled", () -> "false");
        registry.add("spring.jpa.hibernate.ddl-auto", () -> "create-drop");
    }

    @MockitoBean
    private AccountEventPublisherPort accountEventPublisherPort;

    @MockitoBean
    private TransferEventPublisherPort transferEventPublisherPort;

    @MockitoBean
    private KafkaAdmin kafkaAdmin;

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private SpringDataAccountRepository accounts;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.webAppContextSetup(context)
                .defaultRequest(get("/").header("X-User-Email", "titular@bup.test")
                        .header("X-User-Full-Name", "Titular Prueba"))
                .build();
    }

    @Test
    void administrador_ve_la_cuenta_y_sus_productos() throws Exception {
        UUID ownerId = UUID.randomUUID();
        UUID otherOwnerId = UUID.randomUUID();
        mockMvc.perform(post("/accounts").header("X-User-Id", ownerId))
                .andExpect(status().isCreated());
        mockMvc.perform(post("/products").header("X-User-Id", ownerId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"type":"CHECKING","alias":"Cuenta corriente"}
                                """))
                .andExpect(status().isCreated());
        mockMvc.perform(post("/accounts").header("X-User-Id", otherOwnerId))
                .andExpect(status().isCreated());

        var account = accounts.findByUserId(ownerId).orElseThrow();
        account.setStatus(AccountStatus.SUSPENDED);
        accounts.saveAndFlush(account);

        mockMvc.perform(get("/admin/users/{userId}/account", ownerId)
                        .header("X-Admin-Token", "test-admin-secret"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(account.getId().toString()))
                .andExpect(jsonPath("$.userId").value(ownerId.toString()))
                .andExpect(jsonPath("$.status").value("SUSPENDED"))
                .andExpect(jsonPath("$.products.length()").value(2))
                .andExpect(jsonPath("$.products[*].alias").value(
                        org.hamcrest.Matchers.containsInAnyOrder("Cuenta bancaria", "Cuenta corriente")));
    }

    @Test
    void consulta_administrativa_rechaza_credencial_ausente_o_invalida() throws Exception {
        UUID ownerId = UUID.randomUUID();

        mockMvc.perform(get("/admin/users/{userId}/account", ownerId))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/admin/users/{userId}/account", ownerId)
                        .header("X-Admin-Token", "incorrecta"))
                .andExpect(status().isForbidden());
    }

    @Test
    void consulta_administrativa_rechaza_cuenta_inexistente() throws Exception {
        mockMvc.perform(get("/admin/users/{userId}/account", UUID.randomUUID())
                        .header("X-Admin-Token", "test-admin-secret"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString(
                        "Account not found for user")));
    }

    @Test
    void abono_y_consulta_global_rechazan_solicitudes_sin_permiso() throws Exception {
        mockMvc.perform(post("/admin/products/{productId}/credit", UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amount\":100}"))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/admin/transactions"))
                .andExpect(status().isForbidden());
    }
}
