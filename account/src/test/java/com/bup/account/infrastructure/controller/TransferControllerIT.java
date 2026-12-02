package com.bup.account.infrastructure.controller;

import com.bup.account.domain.model.MovementDirection;
import com.bup.account.infrastructure.persistence.entity.ProductMovementEntity;
import com.bup.account.infrastructure.persistence.repository.SpringDataProductMovementRepository;
import com.bup.account.infrastructure.persistence.repository.SpringDataProductRepository;
import com.bup.account.application.dto.UserResponse;
import com.bup.account.infrastructure.client.UserClient;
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

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultHandlers.print;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Transferencia de punta a punta contra PostgreSQL real: HTTP -> caso de uso -> UPDATE atomico
 * -> movimientos persistidos.
 */
@SpringBootTest(properties = "ACCOUNT_ADMIN_TOKEN=test-admin-secret")
@Testcontainers
class TransferControllerIT {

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

    @MockitoBean
    private UserClient userClient;

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private SpringDataProductRepository productRepository;

    @Autowired
    private SpringDataProductMovementRepository movementRepository;

    private MockMvc mockMvc;

    private final UUID userA = UUID.randomUUID();
    private final UUID userB = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.webAppContextSetup(context)
                .defaultRequest(post("/").header("X-Admin-Token", "test-admin-secret")
                        .header("X-User-Email", "titular@bup.test")
                        .header("X-User-Full-Name", "Titular Prueba"))
                .build();
        // El contenedor se comparte entre tests: sin esto, los movimientos de una prueba
        // anterior contaminarian las aserciones de "no se registro ningun movimiento".
        movementRepository.deleteAllInBatch();
    }

    private void createAccount(UUID user) throws Exception {
        mockMvc.perform(post("/accounts").header("X-User-Id", user)).andExpect(status().isCreated());
    }

    private UUID createProduct(UUID user, String type, String alias) throws Exception {
        String body = mockMvc.perform(post("/products").header("X-User-Id", user)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                { "type": "%s", "alias": "%s" }
                                """.formatted(type, alias)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return UUID.fromString(body.split("\"id\":\"")[1].split("\"")[0]);
    }

    /** Deja saldo usando el abono de sandbox del administrador, que es el camino real. */
    private void fund(UUID productId, String amount) throws Exception {
        mockMvc.perform(post("/admin/products/{id}/credit", productId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                { "amount": %s }
                                """.formatted(amount)))
                .andExpect(status().isOk());
        // El abono deja su propio movimiento; se descarta para que las aserciones de la
        // transferencia cuenten solo lo que ella escribe.
        movementRepository.deleteAllInBatch();
    }

    private String transferBody(UUID source, UUID destination, String amount) {
        var sourceProduct = productRepository.findById(source).orElseThrow();
        var destinationProduct = productRepository.findById(destination);
        return """
                { "productAccountNumber": "%s", "destinationCip": "%s",
                  "destinationAccountNumber": "%s", "amount": %s }
                """.formatted(sourceProduct.getCardNumber(),
                destinationProduct.map(p -> p.getCip()).orElse("99999999999999999999"),
                destinationProduct.map(p -> p.getCardNumber()).orElse("9999999999999999"), amount);
    }

    private UUID firstProductOf(UUID user) {
        return productRepository.findByAccount_UserId(user).getFirst().getId();
    }

    @Test
    void sourcePrecheckAcceptsTheSmallestTransferAmount() throws Exception {
        createAccount(userA);
        UUID source = firstProductOf(userA);
        fund(source, "1.0000");
        String number = productRepository.findById(source).orElseThrow().getCardNumber();
        mockMvc.perform(post("/products/valid-product").header("X-User-Id", userA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"productAccountNumber\":\"" + number + "\",\"amount\":0.0001}"))
                .andExpect(status().isOk())
                .andExpect(result -> assertThat(result.getResponse().getContentAsString()).isEqualTo("true"));
    }

    @Test
    @DisplayName("Una clave repetida devuelve el mismo resultado sin mover saldo; otro importe se rechaza")
    void transferencia_idempotente() throws Exception {
        createAccount(userA);
        createAccount(userB);
        UUID source = firstProductOf(userA);
        UUID destination = firstProductOf(userB);
        fund(source, "100.0000");
        String key = UUID.randomUUID().toString();
        String body = transferBody(source, destination, "30.00");

        String first = mockMvc.perform(post("/transfers").header("X-User-Id", userA)
                        .header("Idempotency-Key", key).contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        String second = mockMvc.perform(post("/transfers").header("X-User-Id", userA)
                        .header("Idempotency-Key", key).contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(second).isEqualTo(first);
        assertThat(productRepository.findById(source).orElseThrow().getBalance())
                .isEqualByComparingTo("70.0000");
        assertThat(productRepository.findById(destination).orElseThrow().getBalance())
                .isEqualByComparingTo("30.0000");
        assertThat(movementRepository.findAll()).hasSize(2);

        mockMvc.perform(post("/transfers").header("X-User-Id", userA)
                        .header("Idempotency-Key", key).contentType(MediaType.APPLICATION_JSON)
                        .content(transferBody(source, destination, "31.00")))
                .andExpect(status().isConflict());
        assertThat(movementRepository.findAll()).hasSize(2);
    }

    @Test
    @DisplayName("El abono de sandbox sube el saldo y deja un movimiento CREDIT sin contrapartida")
    void abono_de_sandbox() throws Exception {
        createAccount(userA);
        UUID product = firstProductOf(userA);

        mockMvc.perform(post("/admin/products/{id}/credit", product)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                { "amount": 250.00 }
                                """))
                .andDo(print())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(product.toString()))
                .andExpect(jsonPath("$.balance").value(250.00))
                .andExpect(jsonPath("$.currency").value("PEN"));

        assertThat(productRepository.findById(product).orElseThrow().getBalance())
                .isEqualByComparingTo(new BigDecimal("250.00"));

        List<ProductMovementEntity> movements = movementRepository.findAll();
        assertThat(movements).hasSize(1);
        assertThat(movements.getFirst().getDirection()).isEqualTo(MovementDirection.CREDIT);
        assertThat(movements.getFirst().getOperationType()).isEqualTo("SANDBOX_CREDIT");
        assertThat(movements.getFirst().getCounterpartyCip()).isNull();
        assertThat(movements.getFirst().getBalanceAfter()).isEqualByComparingTo(new BigDecimal("250.00"));
    }

    @Test
    @DisplayName("Abono de sandbox con importe no positivo: 400")
    void abono_de_sandbox_invalido() throws Exception {
        createAccount(userA);
        UUID product = firstProductOf(userA);

        mockMvc.perform(post("/admin/products/{id}/credit", product)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                { "amount": 0 }
                                """))
                .andExpect(status().isBadRequest());

        assertThat(productRepository.findById(product).orElseThrow().getBalance())
                .isEqualByComparingTo(BigDecimal.ZERO);
        assertThat(movementRepository.findAll()).isEmpty();
    }

    @Test
    @DisplayName("Transferencia entre productos de la misma Account")
    void transfiere_dentro_de_la_misma_cuenta() throws Exception {
        createAccount(userA);
        UUID source = firstProductOf(userA);
        UUID destination = createProduct(userA, "CHECKING", "Cuenta principal");
        fund(source, "100.0000");

        mockMvc.perform(post("/transfers").header("X-User-Id", userA)
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(transferBody(source, destination, "30.00")))
                .andDo(print())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.message").value("Transferencia completada"))
                .andExpect(jsonPath("$.operationId").isNotEmpty());

        assertThat(productRepository.findById(source).orElseThrow().getBalance())
                .isEqualByComparingTo(new BigDecimal("70.00"));
        assertThat(productRepository.findById(destination).orElseThrow().getBalance())
                .isEqualByComparingTo(new BigDecimal("30.00"));
    }

    @Test
    @DisplayName("Transferencia entre productos de Accounts distintas")
    void transfiere_entre_cuentas_distintas() throws Exception {
        createAccount(userA);
        createAccount(userB);
        UUID source = firstProductOf(userA);
        UUID destination = firstProductOf(userB);
        fund(source, "200.0000");

        mockMvc.perform(post("/transfers").header("X-User-Id", userA)
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(transferBody(source, destination, "75.50")))
                .andExpect(status().isOk());

        assertThat(productRepository.findById(source).orElseThrow().getBalance())
                .isEqualByComparingTo(new BigDecimal("124.50"));
        assertThat(productRepository.findById(destination).orElseThrow().getBalance())
                .isEqualByComparingTo(new BigDecimal("75.50"));
    }

    @Test
    @DisplayName("Los dos movimientos quedan persistidos con el mismo operationId")
    void registra_los_dos_movimientos() throws Exception {
        createAccount(userA);
        UUID source = firstProductOf(userA);
        UUID destination = createProduct(userA, "SAVINGS", "Viajes");
        fund(source, "100.0000");

        String response = mockMvc.perform(post("/transfers").header("X-User-Id", userA)
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(transferBody(source, destination, "40.00")))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        List<ProductMovementEntity> movements = movementRepository.findAll();
        assertThat(movements).hasSize(2);
        assertThat(response).contains("\"operationId\":\"" + movements.getFirst().getOperationId() + "\"");
        assertThat(movements).extracting(ProductMovementEntity::getOperationId).hasSize(2)
                .containsOnly(movements.getFirst().getOperationId());

        ProductMovementEntity debit = movements.stream()
                .filter(m -> m.getDirection() == MovementDirection.DEBIT).findFirst().orElseThrow();
        ProductMovementEntity credit = movements.stream()
                .filter(m -> m.getDirection() == MovementDirection.CREDIT).findFirst().orElseThrow();

        assertThat(debit.getProduct().getId()).isEqualTo(source);
        assertThat(debit.getAmount()).isEqualByComparingTo(new BigDecimal("40.00"));
        assertThat(debit.getBalanceAfter()).isEqualByComparingTo(new BigDecimal("60.00"));
        assertThat(debit.getOperationType()).isEqualTo("TRANSFER");

        assertThat(credit.getProduct().getId()).isEqualTo(destination);
        assertThat(credit.getBalanceAfter()).isEqualByComparingTo(new BigDecimal("40.00"));

        // El libro de movimientos cuadra con el saldo materializado de cada producto.
        assertThat(movementRepository.sumSignedAmountByProductId(source))
                .isEqualByComparingTo(new BigDecimal("-40.00"));
        assertThat(movementRepository.sumSignedAmountByProductId(destination))
                .isEqualByComparingTo(new BigDecimal("40.00"));
    }

    @Test
    @DisplayName("Sin fondos: 409 y ningun saldo ni movimiento se altera")
    void saldo_insuficiente_no_deja_nada_aplicado() throws Exception {
        createAccount(userA);
        UUID source = firstProductOf(userA);
        UUID destination = createProduct(userA, "CHECKING", "Cuenta principal");
        fund(source, "10.0000");

        mockMvc.perform(post("/transfers").header("X-User-Id", userA)
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(transferBody(source, destination, "500.00")))
                .andDo(print())
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("Insufficient funds")));

        assertThat(productRepository.findById(source).orElseThrow().getBalance())
                .isEqualByComparingTo(new BigDecimal("10.0000"));
        assertThat(productRepository.findById(destination).orElseThrow().getBalance())
                .isEqualByComparingTo(BigDecimal.ZERO);
        assertThat(movementRepository.findAll()).isEmpty();
    }

    @Test
    @DisplayName("Producto inexistente: 400 y nada se mueve")
    void producto_inexistente() throws Exception {
        createAccount(userA);
        UUID source = firstProductOf(userA);
        fund(source, "100.0000");

        mockMvc.perform(post("/transfers").header("X-User-Id", userA)
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(transferBody(source, UUID.randomUUID(), "10.00")))
                .andExpect(status().isBadRequest());

        assertThat(productRepository.findById(source).orElseThrow().getBalance())
                .isEqualByComparingTo(new BigDecimal("100.0000"));
        assertThat(movementRepository.findAll()).isEmpty();
    }

    @Test
    @DisplayName("La tarjeta de origen debe pertenecer al usuario del contexto")
    void rechaza_tarjeta_de_otro_usuario() throws Exception {
        createAccount(userA);
        createAccount(userB);
        UUID source = firstProductOf(userA);
        UUID destination = firstProductOf(userB);
        fund(source, "100.00");

        mockMvc.perform(post("/transfers").header("X-User-Id", userB)
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(transferBody(source, destination, "10.00")))
                .andExpect(status().isBadRequest());

        assertThat(productRepository.findById(source).orElseThrow().getBalance())
                .isEqualByComparingTo("100.00");
        assertThat(productRepository.findById(destination).orElseThrow().getBalance())
                .isEqualByComparingTo(BigDecimal.ZERO);
        assertThat(movementRepository.findAll()).isEmpty();
    }

    @Test
    @DisplayName("El CIP y la tarjeta de destino deben identificar el mismo producto")
    void rechaza_destino_con_cip_y_tarjeta_de_productos_distintos() throws Exception {
        createAccount(userA);
        createAccount(userB);
        UUID source = firstProductOf(userA);
        UUID destination = firstProductOf(userB);
        fund(source, "100.00");
        String body = transferBody(source, destination, "10.00")
                .replace(productRepository.findById(destination).orElseThrow().getCardNumber(),
                        productRepository.findById(source).orElseThrow().getCardNumber());

        mockMvc.perform(post("/transfers").header("X-User-Id", userA)
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest());

        assertThat(productRepository.findById(source).orElseThrow().getBalance())
                .isEqualByComparingTo("100.00");
        assertThat(productRepository.findById(destination).orElseThrow().getBalance())
                .isEqualByComparingTo(BigDecimal.ZERO);
        assertThat(movementRepository.findAll()).isEmpty();
    }

    @Test
    @DisplayName("Importe no positivo: 400")
    void importe_invalido() throws Exception {
        createAccount(userA);
        UUID source = firstProductOf(userA);
        UUID destination = createProduct(userA, "CHECKING", "Cuenta principal");

        mockMvc.perform(post("/transfers").header("X-User-Id", userA)
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(transferBody(source, destination, "-5.00")))
                .andExpect(status().isBadRequest());

        assertThat(movementRepository.findAll()).isEmpty();
    }
}
