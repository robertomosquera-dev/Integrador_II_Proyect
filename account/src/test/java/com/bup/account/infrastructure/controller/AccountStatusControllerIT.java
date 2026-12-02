package com.bup.account.infrastructure.controller;

import com.bup.account.domain.model.AccountStatus;
import com.bup.account.infrastructure.persistence.repository.SpringDataAccountRepository;
import com.bup.account.infrastructure.persistence.repository.SpringDataAccountStatusHistoryRepository;
import com.bup.account.infrastructure.persistence.repository.SpringDataProductRepository;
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
import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultHandlers.print;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Gestion del estado de la Account y su auditoria, contra PostgreSQL real. */
@SpringBootTest(properties = "ACCOUNT_ADMIN_TOKEN=test-admin-secret")
@Testcontainers
class AccountStatusControllerIT {

    @Container
    @ServiceConnection
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine");

    @DynamicPropertySource
    static void schemaFromEntities(DynamicPropertyRegistry registry) {
        registry.add("spring.flyway.enabled", () -> "false");
        registry.add("spring.jpa.hibernate.ddl-auto", () -> "create-drop");
    }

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

    @Autowired
    private SpringDataAccountStatusHistoryRepository historyRepository;

    @Autowired
    private SpringDataProductRepository productRepository;

    private MockMvc mockMvc;

    private final UUID user = UUID.randomUUID();

    private final UUID admin = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.webAppContextSetup(context)
                .defaultRequest(get("/").header("X-User-Email", "titular@bup.test")
                        .header("X-User-Full-Name", "Titular Prueba"))
                .build();
    }

    private UUID createAccount(UUID owner) throws Exception {
        mockMvc.perform(post("/accounts").header("X-User-Id", owner)).andExpect(status().isCreated());
        return accountRepository.findByUserId(owner).orElseThrow().getId();
    }

    private String statusBody(String status, String reason) {
        return """
                { "status": "%s", "reason": "%s" }
                """.formatted(status, reason);
    }

    private void changeStatus(UUID accountId, UUID owner, String status, String reason) throws Exception {
        mockMvc.perform(patch("/accounts/{id}/status", accountId).header("X-User-Id", owner)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(statusBody(status, reason)))
                .andExpect(status().isOk());
    }

    private void changeStatusByAdmin(UUID accountId, UUID owner, String target) throws Exception {
        mockMvc.perform(patch("/admin/users/{userId}/accounts/{accountId}/status", owner, accountId)
                        .header("X-User-Id", admin)
                        .header("X-Admin-Token", "test-admin-secret")
                        .header("X-Account-Owner-Email", "titular@bup.test")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(statusBody(target, "Revision administrativa")))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("El administrador suspende y levanta la suspension con auditoria")
    void administrador_suspende_y_reactiva() throws Exception {
        UUID accountId = createAccount(user);
        changeStatusByAdmin(accountId, user, "SUSPENDED");
        assertThat(accountRepository.findById(accountId).orElseThrow().getStatus())
                .isEqualTo(AccountStatus.SUSPENDED);

        changeStatusByAdmin(accountId, user, "ACTIVE");
        var history = historyRepository.findByAccount_IdOrderByChangedAtDesc(accountId);
        assertThat(history).hasSize(3);
        assertThat(history.get(0).getPreviousStatus()).isEqualTo(AccountStatus.SUSPENDED);
        assertThat(history.get(0).getNewStatus()).isEqualTo(AccountStatus.ACTIVE);
        assertThat(history.get(0).getChangedBy()).isEqualTo(admin);
        assertThat(history.get(1).getPreviousStatus()).isEqualTo(AccountStatus.ACTIVE);
        assertThat(history.get(1).getNewStatus()).isEqualTo(AccountStatus.SUSPENDED);
        assertThat(history.get(1).getChangedBy()).isEqualTo(admin);
    }

    @Test
    @DisplayName("Una credencial administrativa incorrecta no modifica la cuenta")
    void acceso_administrativo_rechaza_sin_permiso() throws Exception {
        UUID accountId = createAccount(user);
        mockMvc.perform(patch("/admin/users/{userId}/accounts/{accountId}/status", user, accountId)
                        .header("X-User-Id", admin)
                        .header("X-Account-Owner-Email", "titular@bup.test")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(statusBody("SUSPENDED", "Intento sin credencial")))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value("Administrative permission required"));

        mockMvc.perform(patch("/admin/users/{userId}/accounts/{accountId}/status", user, accountId)
                        .header("X-User-Id", admin)
                        .header("X-Admin-Token", "invalid")
                        .header("X-Account-Owner-Email", "titular@bup.test")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(statusBody("SUSPENDED", "Intento sin permiso")))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value("Administrative permission required"));

        assertThat(accountRepository.findById(accountId).orElseThrow().getStatus())
                .isEqualTo(AccountStatus.ACTIVE);
        assertThat(historyRepository.findByAccount_IdOrderByChangedAtDesc(accountId)).hasSize(1);
    }

    @Test
    @DisplayName("Crear la Account registra el historial inicial null -> ACTIVE")
    void la_creacion_registra_el_historial_inicial() throws Exception {
        UUID accountId = createAccount(user);

        mockMvc.perform(get("/accounts/{id}/status-history", accountId).header("X-User-Id", user))
                .andDo(print())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].previousStatus").doesNotExist())
                .andExpect(jsonPath("$[0].newStatus").value("ACTIVE"))
                .andExpect(jsonPath("$[0].changedBy").value(user.toString()))
                .andExpect(jsonPath("$[0].reason").value("Creacion de la cuenta"))
                .andExpect(jsonPath("$[0].changedAt").exists());
    }

    @Test
    @DisplayName("ACTIVE -> INACTIVE -> ACTIVE, con su historial")
    void suspende_y_reactiva() throws Exception {
        UUID accountId = createAccount(user);

        changeStatus(accountId, user, "INACTIVE", "Suspension temporal");
        assertThat(accountRepository.findById(accountId).orElseThrow().getStatus())
                .isEqualTo(AccountStatus.INACTIVE);

        changeStatus(accountId, user, "ACTIVE", "Reactivacion");
        assertThat(accountRepository.findById(accountId).orElseThrow().getStatus())
                .isEqualTo(AccountStatus.ACTIVE);

        // Mas reciente primero: reactivacion, suspension, creacion.
        mockMvc.perform(get("/accounts/{id}/status-history", accountId).header("X-User-Id", user))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(3))
                .andExpect(jsonPath("$[0].previousStatus").value("INACTIVE"))
                .andExpect(jsonPath("$[0].newStatus").value("ACTIVE"))
                .andExpect(jsonPath("$[0].reason").value("Reactivacion"))
                .andExpect(jsonPath("$[1].previousStatus").value("ACTIVE"))
                .andExpect(jsonPath("$[1].newStatus").value("INACTIVE"))
                .andExpect(jsonPath("$[2].newStatus").value("ACTIVE"));
    }

    @Test
    @DisplayName("El propietario no puede cerrar una cuenta activa")
    void no_cierra_desde_activa() throws Exception {
        UUID accountId = createAccount(user);

        mockMvc.perform(patch("/accounts/{id}/status", accountId).header("X-User-Id", user)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(statusBody("CLOSED", "Cierre definitivo de la cuenta")))
                .andExpect(status().isConflict());

        assertThat(accountRepository.findById(accountId).orElseThrow().getStatus())
                .isEqualTo(AccountStatus.ACTIVE);
        assertThat(historyRepository.findByAccount_IdOrderByChangedAtDesc(accountId)).hasSize(1);
    }

    @Test
    @DisplayName("El propietario no puede cerrar una cuenta inactiva")
    void no_cierra_desde_inactiva() throws Exception {
        UUID accountId = createAccount(user);
        changeStatus(accountId, user, "INACTIVE", "Pausa voluntaria");

        mockMvc.perform(patch("/accounts/{id}/status", accountId).header("X-User-Id", user)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(statusBody("CLOSED", "Cierre definitivo de la cuenta")))
                .andExpect(status().isConflict());

        assertThat(accountRepository.findById(accountId).orElseThrow().getStatus())
                .isEqualTo(AccountStatus.INACTIVE);
        assertThat(historyRepository.findByAccount_IdOrderByChangedAtDesc(accountId)).hasSize(2);
    }

    @Test
    @DisplayName("El administrador no cierra una cuenta con saldo, incluso si el producto esta inactivo")
    void admin_no_cierra_cuenta_con_saldo() throws Exception {
        UUID accountId = createAccount(user);
        var product = productRepository.findByAccount_UserId(user).getFirst();
        product.setBalance(new BigDecimal("0.01"));
        productRepository.saveAndFlush(product);

        mockMvc.perform(patch("/admin/users/{userId}/accounts/{accountId}/status", user, accountId)
                        .header("X-User-Id", admin)
                        .header("X-Admin-Token", "test-admin-secret")
                        .header("X-Account-Owner-Email", "titular@bup.test")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(statusBody("CLOSED", "Cierre administrativo")))
                .andExpect(status().isConflict());

        assertThat(accountRepository.findById(accountId).orElseThrow().getStatus())
                .isEqualTo(AccountStatus.ACTIVE);
        assertThat(historyRepository.findByAccount_IdOrderByChangedAtDesc(accountId)).hasSize(1);
    }

    @Test
    @DisplayName("CLOSED no vuelve a ACTIVE ni a INACTIVE: 409 y sin historial nuevo")
    void una_cuenta_cerrada_no_se_reabre() throws Exception {
        UUID accountId = createAccount(user);
        var closed = accountRepository.findById(accountId).orElseThrow();
        closed.setStatus(AccountStatus.CLOSED);
        accountRepository.saveAndFlush(closed);
        int historyBefore = historyRepository.findByAccount_IdOrderByChangedAtDesc(accountId).size();

        for (String target : new String[]{"ACTIVE", "INACTIVE"}) {
            mockMvc.perform(patch("/accounts/{id}/status", accountId).header("X-User-Id", user)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(statusBody(target, "Intento de reapertura")))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.message").value(containsString("Owner cannot change account status")));
        }

        assertThat(accountRepository.findById(accountId).orElseThrow().getStatus())
                .isEqualTo(AccountStatus.CLOSED);
        assertThat(historyRepository.findByAccount_IdOrderByChangedAtDesc(accountId)).hasSize(historyBefore);
    }

    @Test
    @DisplayName("El propietario no puede modificar una cuenta suspendida")
    void cuenta_suspendida_rechaza_al_propietario() throws Exception {
        UUID accountId = createAccount(user);
        var suspended = accountRepository.findById(accountId).orElseThrow();
        suspended.setStatus(AccountStatus.SUSPENDED);
        accountRepository.saveAndFlush(suspended);

        for (String target : new String[]{"ACTIVE", "INACTIVE"}) {
            mockMvc.perform(patch("/accounts/{id}/status", accountId).header("X-User-Id", user)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(statusBody(target, "Intento del propietario")))
                    .andExpect(status().isConflict());
        }

        assertThat(accountRepository.findById(accountId).orElseThrow().getStatus())
                .isEqualTo(AccountStatus.SUSPENDED);
        assertThat(historyRepository.findByAccount_IdOrderByChangedAtDesc(accountId)).hasSize(1);
    }

    @Test
    @DisplayName("Transicion al mismo estado: 409")
    void rechaza_la_transicion_al_mismo_estado() throws Exception {
        UUID accountId = createAccount(user);

        mockMvc.perform(patch("/accounts/{id}/status", accountId).header("X-User-Id", user)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(statusBody("ACTIVE", "Sin cambio")))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value(containsString("ACTIVE -> ACTIVE")));

        assertThat(historyRepository.findByAccount_IdOrderByChangedAtDesc(accountId)).hasSize(1);
    }

    @Test
    @DisplayName("Un usuario no puede cambiar el estado ni ver el historial de otra Account")
    void no_se_puede_operar_sobre_la_cuenta_de_otro() throws Exception {
        UUID otherUser = UUID.randomUUID();
        UUID otherAccountId = createAccount(otherUser);
        createAccount(user);

        mockMvc.perform(patch("/accounts/{id}/status", otherAccountId).header("X-User-Id", user)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(statusBody("INACTIVE", "Ajena")))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("Account does not belong to the current user"));

        mockMvc.perform(get("/accounts/{id}/status-history", otherAccountId).header("X-User-Id", user))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("Account does not belong to the current user"));

        // La cuenta ajena sigue intacta.
        assertThat(accountRepository.findById(otherAccountId).orElseThrow().getStatus())
                .isEqualTo(AccountStatus.ACTIVE);
    }

    @Test
    @DisplayName("Account inexistente: 400")
    void cuenta_inexistente() throws Exception {
        mockMvc.perform(get("/accounts/{id}/status-history", UUID.randomUUID()).header("X-User-Id", user))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(containsString("Account not found")));
    }
}
