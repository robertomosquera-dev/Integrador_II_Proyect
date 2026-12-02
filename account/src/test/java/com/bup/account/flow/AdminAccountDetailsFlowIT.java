package com.bup.account.flow;

import com.bup.account.config.AccountIntegrationTest;
import com.bup.account.domain.model.AccountStatus;
import com.bup.account.infrastructure.persistence.repository.SpringDataAccountRepository;
import com.bup.account.support.database.DatabaseCleaner;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@AccountIntegrationTest
class AdminAccountDetailsFlowIT {

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private SpringDataAccountRepository accounts;

    private MockMvc mockMvc;

    @Autowired
    private DatabaseCleaner databaseCleaner;

    @BeforeEach
    void setUp() {
        databaseCleaner.clean();
        mockMvc = MockMvcBuilders.webAppContextSetup(context).addFilters(context.getBean(org.springframework.security.web.FilterChainProxy.class))
                .defaultRequest(get("/").header("X-User-Email", "titular@bup.test")
                        .header("X-User-Full-Name", "Titular Prueba"))
                .build();
    }

    @Test
    void administrador_ve_la_cuenta_y_sus_productos() throws Exception {
        UUID ownerId = UUID.randomUUID();
        UUID otherOwnerId = UUID.randomUUID();
        mockMvc.perform(post("/accounts").with(com.bup.account.support.security.TestAuth.user(ownerId)))
                .andExpect(status().isCreated());
        mockMvc.perform(post("/products").with(com.bup.account.support.security.TestAuth.user(ownerId))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"type":"CHECKING","alias":"Cuenta corriente"}
                                """))
                .andExpect(status().isCreated());
        mockMvc.perform(post("/accounts").with(com.bup.account.support.security.TestAuth.user(otherOwnerId)))
                .andExpect(status().isCreated());

        var account = accounts.findByUserId(ownerId).orElseThrow();
        account.setStatus(AccountStatus.SUSPENDED);
        accounts.saveAndFlush(account);

        mockMvc.perform(get("/admin/users/{userId}/account", ownerId)
                        .header("Authorization", "Bearer " + com.bup.account.support.security.TestAuth.token(com.bup.account.support.security.TestAuth.ADMIN, true)))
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
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/admin/users/{userId}/account", ownerId)
                        .header("X-Admin-Token", "incorrecta"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void consulta_administrativa_rechaza_cuenta_inexistente() throws Exception {
        mockMvc.perform(get("/admin/users/{userId}/account", UUID.randomUUID())
                        .with(com.bup.account.support.security.TestAuth.admin()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString(
                        "Account not found for user")));
    }

    @Test
    void abono_y_consulta_global_rechazan_solicitudes_sin_autenticacion() throws Exception {
        mockMvc.perform(post("/admin/products/{productId}/credit", UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amount\":100}"))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(get("/admin/transactions"))
                .andExpect(status().isUnauthorized());
    }
}
