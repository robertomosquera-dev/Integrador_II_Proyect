package com.bup.account.infrastructure.controller;

import com.bup.account.infrastructure.persistence.entity.ProductMovementEntity;
import com.bup.account.infrastructure.persistence.repository.SpringDataProductMovementRepository;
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

import java.util.Comparator;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultHandlers.print;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Consulta administrativa del flujo de transacciones, contra PostgreSQL real.
 * <p>
 * Los movimientos se generan por el camino real (abonos de sandbox), no insertando filas a mano.
 */
@SpringBootTest(properties = "ACCOUNT_ADMIN_TOKEN=test-admin-secret")
@Testcontainers
class AdminTransactionsIT {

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
    private SpringDataProductMovementRepository movementRepository;

    @Autowired
    private SpringDataProductRepository productRepository;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.webAppContextSetup(context)
                .defaultRequest(get("/").header("X-Admin-Token", "test-admin-secret")
                        .header("X-User-Email", "titular@bup.test")
                        .header("X-User-Full-Name", "Titular Prueba"))
                .build();
        movementRepository.deleteAllInBatch();
    }

    /** Genera n movimientos de importes 100, 200, ... n*100 mediante abonos de sandbox. */
    private UUID givenMovements(int count) throws Exception {
        UUID user = UUID.randomUUID();
        mockMvc.perform(post("/accounts").header("X-User-Id", user)).andExpect(status().isCreated());
        UUID productId = productRepository.findByAccount_UserId(user).getFirst().getId();

        for (int i = 1; i <= count; i++) {
            mockMvc.perform(post("/admin/products/{id}/credit", productId)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{ \"amount\": %d.00 }".formatted(i * 100)))
                    .andExpect(status().isOk());
        }
        return productId;
    }

    @Test
    @DisplayName("Primera pagina, con el total y el numero de paginas")
    void primera_pagina() throws Exception {
        givenMovements(5);

        mockMvc.perform(get("/admin/transactions").param("page", "0").param("size", "2"))
                .andDo(print())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(2))
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.size").value(2))
                .andExpect(jsonPath("$.totalElements").value(5))
                .andExpect(jsonPath("$.totalPages").value(3));
    }

    @Test
    @DisplayName("Segunda pagina: contenido distinto al de la primera")
    void segunda_pagina() throws Exception {
        givenMovements(5);

        String first = mockMvc.perform(get("/admin/transactions").param("page", "0").param("size", "2"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        String second = mockMvc.perform(get("/admin/transactions").param("page", "1").param("size", "2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page").value(1))
                .andExpect(jsonPath("$.content.length()").value(2))
                .andReturn().getResponse().getContentAsString();

        assertThat(second).isNotEqualTo(first);
    }

    @Test
    @DisplayName("El tamano de pagina es configurable y la ultima pagina puede venir incompleta")
    void size_configurable() throws Exception {
        givenMovements(5);

        mockMvc.perform(get("/admin/transactions").param("size", "4"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(4));

        mockMvc.perform(get("/admin/transactions").param("page", "1").param("size", "4"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(1));
    }

    @Test
    @DisplayName("Sin sort explicito, las mas recientes primero")
    void orden_por_defecto_descendente() throws Exception {
        givenMovements(4);

        mockMvc.perform(get("/admin/transactions"))
                .andExpect(status().isOk())
                // Se crearon en orden ascendente de importe, asi que la ultima es la mayor.
                .andExpect(jsonPath("$.content[0].amount").value(400.0000))
                .andExpect(jsonPath("$.content[3].amount").value(100.0000));
    }

    @Test
    @DisplayName("El orden es configurable por query param")
    void orden_configurable() throws Exception {
        givenMovements(4);

        mockMvc.perform(get("/admin/transactions").param("sort", "amount,asc"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].amount").value(100.0000))
                .andExpect(jsonPath("$.content[3].amount").value(400.0000));

        mockMvc.perform(get("/admin/transactions").param("sort", "createdAt,asc"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].amount").value(100.0000));
    }

    @Test
    @DisplayName("Filtro minAmount")
    void filtra_por_importe_minimo() throws Exception {
        givenMovements(5);

        mockMvc.perform(get("/admin/transactions").param("minAmount", "300"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(3))
                .andExpect(jsonPath("$.content[2].amount").value(300.0000));
    }

    @Test
    @DisplayName("Filtro maxAmount")
    void filtra_por_importe_maximo() throws Exception {
        givenMovements(5);

        mockMvc.perform(get("/admin/transactions").param("maxAmount", "200"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(2))
                .andExpect(jsonPath("$.content[0].amount").value(200.0000));
    }

    @Test
    @DisplayName("Filtro combinado minAmount + maxAmount")
    void filtra_por_rango() throws Exception {
        givenMovements(5);

        mockMvc.perform(get("/admin/transactions")
                        .param("minAmount", "200").param("maxAmount", "400"))
                .andDo(print())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(3))
                .andExpect(jsonPath("$.content[0].amount").value(400.0000))
                .andExpect(jsonPath("$.content[2].amount").value(200.0000));
    }

    @Test
    @DisplayName("Sin transacciones: pagina vacia, no error")
    void sin_transacciones() throws Exception {
        mockMvc.perform(get("/admin/transactions"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(0))
                .andExpect(jsonPath("$.totalElements").value(0))
                .andExpect(jsonPath("$.totalPages").value(0));
    }

    @Test
    @DisplayName("La consulta no altera ningun dato")
    void la_consulta_no_modifica_nada() throws Exception {
        givenMovements(4);

        List<String> before = snapshot();

        mockMvc.perform(get("/admin/transactions").param("size", "2")).andExpect(status().isOk());
        mockMvc.perform(get("/admin/transactions").param("minAmount", "200")).andExpect(status().isOk());
        mockMvc.perform(get("/admin/transactions").param("sort", "amount,asc")).andExpect(status().isOk());

        assertThat(snapshot()).isEqualTo(before);
    }

    private List<String> snapshot() {
        return movementRepository.findAll().stream()
                .sorted(Comparator.comparing(ProductMovementEntity::getCreatedAt))
                .map(m -> m.getId() + "|" + m.getOperationId() + "|" + m.getOperationType() + "|"
                        + m.getDirection() + "|" + m.getAmount().stripTrailingZeros() + "|"
                        + m.getBalanceAfter().stripTrailingZeros() + "|" + m.getCreatedAt())
                .toList();
    }

    @Test
    @DisplayName("Solo lectura: el endpoint no acepta POST, PUT, PATCH ni DELETE")
    void solo_lectura() throws Exception {
        mockMvc.perform(post("/admin/transactions").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isMethodNotAllowed());
        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .put("/admin/transactions"))
                .andExpect(status().isMethodNotAllowed());
        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .patch("/admin/transactions"))
                .andExpect(status().isMethodNotAllowed());
        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .delete("/admin/transactions"))
                .andExpect(status().isMethodNotAllowed());
    }

    @Test
    @DisplayName("Los importes fuera de rango no aparecen aunque exista la transaccion")
    void el_filtro_excluye_de_verdad() throws Exception {
        givenMovements(5);

        mockMvc.perform(get("/admin/transactions").param("minAmount", "600"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(0));

        assertThat(movementRepository.findAll()).hasSize(5);
    }
}
