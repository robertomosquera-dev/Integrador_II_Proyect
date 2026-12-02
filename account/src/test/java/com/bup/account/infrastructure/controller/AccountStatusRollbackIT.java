package com.bup.account.infrastructure.controller;

import com.bup.account.application.port.out.AccountStatusHistoryRepositoryPort;
import com.bup.account.domain.model.AccountStatus;
import com.bup.account.domain.model.AccountStatusHistory;
import com.bup.account.infrastructure.persistence.repository.SpringDataAccountRepository;
import com.bup.account.application.port.out.AccountEventPublisherPort;
import com.bup.account.application.port.out.TransferEventPublisherPort;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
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

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Comprueba que el cambio de estado y su registro de auditoria se revierten juntos.
 * <p>
 * Se sustituye el puerto del historial por un doble que falla al registrar el cambio: si la
 * transaccion fuese incorrecta, la Account quedaria INACTIVE sin historial.
 */
@SpringBootTest(properties = "ACCOUNT_ADMIN_TOKEN=test-admin-secret")
@Testcontainers
class AccountStatusRollbackIT {

    @Container
    @ServiceConnection
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine");

    @DynamicPropertySource
    static void schemaFromEntities(DynamicPropertyRegistry registry) {
        registry.add("spring.flyway.enabled", () -> "false");
        registry.add("spring.jpa.hibernate.ddl-auto", () -> "create-drop");
    }

    @MockitoBean
    private AccountStatusHistoryRepositoryPort accountStatusHistoryRepositoryPort;

    /** El producer se sustituye por un doble: estos tests no dependen de un broker de Kafka. */
    @MockitoBean
    private AccountEventPublisherPort accountEventPublisherPort;

    @MockitoBean
    private TransferEventPublisherPort transferEventPublisherPort;

    @MockitoBean
    private KafkaAdmin kafkaAdmin;

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private SpringDataAccountRepository accountRepository;

    private MockMvc mockMvc;

    private final UUID user = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.webAppContextSetup(context)
                .defaultRequest(post("/").header("X-User-Email", "titular@bup.test")
                        .header("X-User-Full-Name", "Titular Prueba"))
                .build();
    }

    @Test
    @DisplayName("Si falla el registro del historial, el cambio de estado no queda aplicado")
    void el_cambio_y_su_historial_se_revierten_juntos() throws Exception {
        // El alta necesita que el historial funcione; solo se hace fallar el cambio posterior,
        // que es el que trae previousStatus.
        when(accountStatusHistoryRepositoryPort.create(any(AccountStatusHistory.class)))
                .thenAnswer(call -> {
                    AccountStatusHistory history = call.getArgument(0);
                    if (history.getPreviousStatus() != null) {
                        throw new IllegalStateException("Historial caido");
                    }
                    return history;
                });

        mockMvc.perform(post("/accounts").header("X-User-Id", user)).andExpect(status().isCreated());
        UUID accountId = accountRepository.findByUserId(user).orElseThrow().getId();
        assertThat(accountRepository.findById(accountId).orElseThrow().getStatus())
                .isEqualTo(AccountStatus.ACTIVE);

        // El manejador global traduce el fallo a 409; lo relevante es que la transaccion ya
        // habia hecho rollback antes de llegar ahi.
        mockMvc.perform(patch("/accounts/{id}/status", accountId).header("X-User-Id", user)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                { "status": "INACTIVE", "reason": "Suspension temporal" }
                                """))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("Historial caido"));

        // Sin el rollback, aqui habria una cuenta INACTIVE sin su registro de auditoria.
        assertThat(accountRepository.findById(accountId).orElseThrow().getStatus())
                .isEqualTo(AccountStatus.ACTIVE);
    }

    @Test
    @DisplayName("Si falla el historial administrativo, la suspension se revierte")
    void la_suspension_administrativa_y_su_historial_se_revierten_juntos() throws Exception {
        when(accountStatusHistoryRepositoryPort.create(any(AccountStatusHistory.class)))
                .thenAnswer(call -> {
                    AccountStatusHistory history = call.getArgument(0);
                    if (history.getPreviousStatus() != null) {
                        throw new IllegalStateException("Historial caido");
                    }
                    return history;
                });

        UUID owner = UUID.randomUUID();
        mockMvc.perform(post("/accounts").header("X-User-Id", owner)).andExpect(status().isCreated());
        UUID accountId = accountRepository.findByUserId(owner).orElseThrow().getId();

        mockMvc.perform(patch("/admin/users/{userId}/accounts/{accountId}/status", owner, accountId)
                        .header("X-User-Id", UUID.randomUUID())
                        .header("X-Admin-Token", "test-admin-secret")
                        .header("X-Account-Owner-Email", "titular@bup.test")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                { "status": "SUSPENDED", "reason": "Revision administrativa" }
                                """))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("Historial caido"));

        assertThat(accountRepository.findById(accountId).orElseThrow().getStatus())
                .isEqualTo(AccountStatus.ACTIVE);
    }
}
