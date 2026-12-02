package com.bup.account.flow;

import com.bup.account.config.AccountIntegrationTest;
import com.bup.account.domain.model.AccountStatus;
import com.bup.account.domain.model.ProductStatus;
import com.bup.account.infrastructure.persistence.entity.AccountEntity;
import com.bup.account.infrastructure.persistence.entity.ProductEntity;
import com.bup.account.infrastructure.persistence.repository.SpringDataAccountRepository;
import com.bup.account.infrastructure.persistence.repository.SpringDataProductRepository;
import com.bup.account.support.database.DatabaseCleaner;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultHandlers.print;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Recorrido completo Account -> Product: HTTP -> controller -> caso de uso -> puerto ->
 * adaptador JPA -> PostgreSQL real levantado con Testcontainers.
 * <p>
 * El usuario llega por la cabecera {@code X-User-Id}, que es lo que hoy simula el token; ningun
 * DTO ni ninguna URL lo lleva.
 * <p>
 * El esquema real se prepara mediante Flyway y se valida con Hibernate.
 */
@AccountIntegrationTest
class AccountOpeningFlowIT {

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private SpringDataAccountRepository accountRepository;

    @Autowired
    private SpringDataProductRepository productRepository;

    private MockMvc mockMvc;

    private final UUID user = UUID.randomUUID();

    @Autowired
    private DatabaseCleaner databaseCleaner;

    @Autowired
    private JdbcTemplate jdbc;

    @BeforeEach
    void setUp() {
        databaseCleaner.clean();
        mockMvc = MockMvcBuilders.webAppContextSetup(context).addFilters(context.getBean(org.springframework.security.web.FilterChainProxy.class))
                .defaultRequest(get("/").header("Authorization", "Bearer " + com.bup.account.support.security.TestAuth.token(com.bup.account.support.security.TestAuth.ADMIN, true))
                        .header("X-User-Email", "titular@bup.test")
                        .header("X-User-Full-Name", "Titular Prueba"))
                .build();
    }

    private String createProductBody(String type, String alias) {
        return """
                { "type": "%s", "alias": "%s" }
                """.formatted(type, alias);
    }

    @Test
    @DisplayName("POST /accounts crea la Account y su Product SAVINGS inicial")
    void crea_la_cuenta_con_su_producto_inicial() throws Exception {
        mockMvc.perform(post("/accounts").with(com.bup.account.support.security.TestAuth.user(user)))
                .andDo(print())
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").exists())
                .andExpect(jsonPath("$.userId").value(user.toString()))
                .andExpect(jsonPath("$.status").value("ACTIVE"))
                .andExpect(jsonPath("$.products.length()").value(1))
                .andExpect(jsonPath("$.products[0].type").value("SAVINGS"))
                .andExpect(jsonPath("$.products[0].alias").value("Cuenta bancaria"))
                .andExpect(jsonPath("$.products[0].balance").value(0))
                .andExpect(jsonPath("$.products[0].currency").value("PEN"))
                .andExpect(jsonPath("$.products[0].cardNumber").value(org.hamcrest.Matchers.matchesRegex("\\d{16}")))
                .andExpect(jsonPath("$.openedAt").exists())
                .andExpect(jsonPath("$.createdAt").exists());

        AccountEntity account = accountRepository.findByUserId(user).orElseThrow();
        assertThat(account.getStatus()).isEqualTo(AccountStatus.ACTIVE);

        List<ProductEntity> products = productRepository.findByAccount_UserId(user);
        assertThat(products).hasSize(1);

        ProductEntity product = products.getFirst();
        assertThat(product.getAccount().getId()).isEqualTo(account.getId());
        assertThat(product.getBalance()).isEqualByComparingTo(BigDecimal.ZERO);
        assertThat(product.getCurrency()).isEqualTo("PEN");
        assertThat(product.getStatus()).isEqualTo(ProductStatus.ACTIVE);
        assertThat(product.getCip()).hasSize(20).containsOnlyDigits();
        assertThat(product.getCardNumber()).hasSize(16).containsOnlyDigits();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM account_status_history WHERE account_id = ?",
                Long.class, account.getId())).isEqualTo(1);
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM account_event_outbox
                WHERE correlation_id = ? AND event_type = 'ACCOUNT_STATUS_CHANGED' AND published_at IS NULL
                """, Long.class, account.getId())).isEqualTo(1);
    }

    @Test
    @DisplayName("POST /products anade productos hasta el limite de 3 activos")
    void crea_productos_adicionales_hasta_el_limite() throws Exception {
        mockMvc.perform(post("/accounts").with(com.bup.account.support.security.TestAuth.user(user))).andExpect(status().isCreated());

        mockMvc.perform(post("/products").with(com.bup.account.support.security.TestAuth.user(user))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createProductBody("CHECKING", "Cuenta principal")))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.type").value("CHECKING"))
                .andExpect(jsonPath("$.alias").value("Cuenta principal"))
                .andExpect(jsonPath("$.balance").value(0))
                .andExpect(jsonPath("$.currency").value("PEN"));

        mockMvc.perform(post("/products").with(com.bup.account.support.security.TestAuth.user(user))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createProductBody("SAVINGS", "Viajes")))
                .andExpect(status().isCreated());

        assertThat(productRepository.findByAccount_UserId(user)).hasSize(3);
    }

    @Test
    @DisplayName("GET /products devuelve solo los productos del usuario actual")
    void lista_solo_los_productos_propios() throws Exception {
        UUID otherUser = UUID.randomUUID();
        mockMvc.perform(post("/accounts").with(com.bup.account.support.security.TestAuth.user(user))).andExpect(status().isCreated());
        mockMvc.perform(post("/accounts").with(com.bup.account.support.security.TestAuth.user(otherUser))).andExpect(status().isCreated());

        mockMvc.perform(post("/products").with(com.bup.account.support.security.TestAuth.user(otherUser))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createProductBody("CHECKING", "De otro")))
                .andExpect(status().isCreated());

        mockMvc.perform(get("/products").with(com.bup.account.support.security.TestAuth.user(user)))
                .andDo(print())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].alias").value("Cuenta bancaria"));

        mockMvc.perform(get("/products").with(com.bup.account.support.security.TestAuth.user(otherUser)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2));
    }

    @Test
    @DisplayName("GET /products/destinations/{cip} confirma un destinatario activo sin exponer saldo")
    void busca_un_producto_destinatario_por_cip() throws Exception {
        mockMvc.perform(post("/accounts").with(com.bup.account.support.security.TestAuth.user(user))).andExpect(status().isCreated());
        ProductEntity product = productRepository.findByAccount_UserId(user).getFirst();

        mockMvc.perform(get("/products/destinations/{cip}", product.getCip())
                        .with(com.bup.account.support.security.TestAuth.user(user)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.cip").value(product.getCip()))
                .andExpect(jsonPath("$.destinationAccountNumber").value(product.getCardNumber()))
                .andExpect(jsonPath("$.ownerFullName").value("Titular Prueba"))
                .andExpect(jsonPath("$.balance").doesNotExist());
    }

    @Test
    @DisplayName("GET /products/{id} devuelve el detalle del producto propio con su saldo")
    void consulta_un_producto_propio() throws Exception {
        mockMvc.perform(post("/accounts").with(com.bup.account.support.security.TestAuth.user(user))).andExpect(status().isCreated());
        UUID productId = productRepository.findByAccount_UserId(user).getFirst().getId();

        mockMvc.perform(post("/admin/products/{id}/credit", productId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                { "amount": 1500.00 }
                                """))
                .andExpect(status().isOk());

        mockMvc.perform(get("/products/{id}", productId).with(com.bup.account.support.security.TestAuth.user(user)))
                .andDo(print())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(productId.toString()))
                .andExpect(jsonPath("$.type").value("SAVINGS"))
                .andExpect(jsonPath("$.alias").value("Cuenta bancaria"))
                .andExpect(jsonPath("$.balance").value(1500.00))
                .andExpect(jsonPath("$.currency").value("PEN"))
                .andExpect(jsonPath("$.status").value("ACTIVE"));
    }

    @Test
    @DisplayName("GET /products/{id} de un producto inexistente: 400")
    void consulta_un_producto_inexistente() throws Exception {
        mockMvc.perform(post("/accounts").with(com.bup.account.support.security.TestAuth.user(user))).andExpect(status().isCreated());

        mockMvc.perform(get("/products/{id}", UUID.randomUUID()).with(com.bup.account.support.security.TestAuth.user(user)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(containsString("Product not found")));
    }

    @Test
    @DisplayName("GET /products/{id} de un producto ajeno: 409 aunque se conozca el UUID")
    void consulta_un_producto_de_otro_usuario() throws Exception {
        UUID otherUser = UUID.randomUUID();
        mockMvc.perform(post("/accounts").with(com.bup.account.support.security.TestAuth.user(user))).andExpect(status().isCreated());
        mockMvc.perform(post("/accounts").with(com.bup.account.support.security.TestAuth.user(otherUser))).andExpect(status().isCreated());

        UUID otherProductId = productRepository.findByAccount_UserId(otherUser).getFirst().getId();

        mockMvc.perform(get("/products/{id}", otherProductId).with(com.bup.account.support.security.TestAuth.user(user)))
                .andDo(print())
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("Product does not belong to the current user"));
    }

    @Test
    @DisplayName("GET /products/{id}/movements devuelve el historial, del mas reciente primero")
    void consulta_los_movimientos_de_un_producto_propio() throws Exception {
        mockMvc.perform(post("/accounts").with(com.bup.account.support.security.TestAuth.user(user))).andExpect(status().isCreated());
        UUID productId = productRepository.findByAccount_UserId(user).getFirst().getId();

        mockMvc.perform(post("/admin/products/{id}/credit", productId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                { "amount": 1000.00 }
                                """))
                .andExpect(status().isOk());

        String destinationCip = mockMvc.perform(post("/products").with(com.bup.account.support.security.TestAuth.user(user))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createProductBody("CHECKING", "Destino")))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString().split("\"cip\":\"")[1].split("\"")[0];

        mockMvc.perform(post("/transfers").with(com.bup.account.support.security.TestAuth.user(user))
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                { "productAccountNumber": "%s", "destinationCip": "%s", "destinationAccountNumber": "%s", "amount": 150.00 }
                                """.formatted(productRepository.findById(productId).orElseThrow().getCardNumber(),
                                        destinationCip, productRepository.findByCip(destinationCip).orElseThrow().getCardNumber())))
                .andExpect(status().isOk());

        mockMvc.perform(get("/products/{id}/movements", productId).with(com.bup.account.support.security.TestAuth.user(user)))
                .andDo(print())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                // El mas reciente primero: la transferencia va antes que el abono de sandbox.
                .andExpect(jsonPath("$[0].operationType").value("TRANSFER"))
                .andExpect(jsonPath("$[0].direction").value("DEBIT"))
                .andExpect(jsonPath("$[0].amount").value(150.00))
                .andExpect(jsonPath("$[0].balanceAfter").value(850.00))
                .andExpect(jsonPath("$[0].createdAt").exists())
                .andExpect(jsonPath("$[1].operationType").value("SANDBOX_CREDIT"))
                .andExpect(jsonPath("$[1].direction").value("CREDIT"));
    }

    @Test
    @DisplayName("GET /products/{id}/movements de un producto sin movimientos: lista vacia")
    void consulta_movimientos_de_un_producto_sin_movimientos() throws Exception {
        mockMvc.perform(post("/accounts").with(com.bup.account.support.security.TestAuth.user(user))).andExpect(status().isCreated());
        UUID productId = productRepository.findByAccount_UserId(user).getFirst().getId();

        mockMvc.perform(get("/products/{id}/movements", productId).with(com.bup.account.support.security.TestAuth.user(user)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));
    }

    @Test
    @DisplayName("GET /products/{id}/movements de un producto ajeno: 409")
    void consulta_movimientos_de_un_producto_de_otro_usuario() throws Exception {
        UUID otherUser = UUID.randomUUID();
        mockMvc.perform(post("/accounts").with(com.bup.account.support.security.TestAuth.user(user))).andExpect(status().isCreated());
        mockMvc.perform(post("/accounts").with(com.bup.account.support.security.TestAuth.user(otherUser))).andExpect(status().isCreated());

        UUID otherProductId = productRepository.findByAccount_UserId(otherUser).getFirst().getId();

        mockMvc.perform(get("/products/{id}/movements", otherProductId).with(com.bup.account.support.security.TestAuth.user(user)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("Product does not belong to the current user"));
    }

    @Test
    @DisplayName("PATCH /products/{id}/alias cambia el alias del producto propio")
    void cambia_el_alias() throws Exception {
        mockMvc.perform(post("/accounts").with(com.bup.account.support.security.TestAuth.user(user))).andExpect(status().isCreated());
        UUID productId = productRepository.findByAccount_UserId(user).getFirst().getId();

        mockMvc.perform(patch("/products/{id}/alias", productId).with(com.bup.account.support.security.TestAuth.user(user))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                { "alias": "Mis ahorros" }
                                """))
                .andDo(print())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.alias").value("Mis ahorros"));

        assertThat(productRepository.findById(productId).orElseThrow().getAlias())
                .isEqualTo("Mis ahorros");
    }
}
