package com.integrador.transaction.http;

import static com.integrador.transaction.support.data.TransferTestData.input;

import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.integrador.transaction.application.TransferCoordinator;
import com.integrador.transaction.persistence.TransferStore;
import com.integrador.transaction.security.*;
import com.integrador.transaction.support.TestAuth;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import tools.jackson.databind.ObjectMapper;

import java.util.UUID;

@WebMvcTest(TransferController.class)
@Import({
    SecurityConfiguration.class,
    JwtConfiguration.class,
    TransferControllerWebTest.MvcSecurity.class
})
class TransferControllerWebTest {
    @org.springframework.boot.test.context.TestConfiguration
    @org.springframework.security.config.annotation.web.configuration.EnableWebSecurity
    static class MvcSecurity {}

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry p) {
        p.add("transaction.security.public-key", () -> TestAuth.PUBLIC_KEY);
        p.add("transaction.security.issuer", () -> TestAuth.ISSUER);
        p.add("transaction.security.audience", () -> TestAuth.AUDIENCE);
    }

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @MockitoBean TransferStore store;
    @MockitoBean TransferCoordinator coordinator;
    final String bearer = "Bearer " + TestAuth.token(UUID.randomUUID(), false);

    @Test
    void sameAccountIsInvalidBeforeReservation() throws Exception {
        String body =
                json.writeValueAsString(input("10", "Lunch"))
                        .replace("2222222222222222", "1111111111111111");
        mvc.perform(
                        post("/transfers")
                                .header("Authorization", bearer)
                                .header("Idempotency-Key", "one")
                                .contentType("application/json")
                                .content(body))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(store, coordinator);
    }

    @Test
    void bodyCannotSupplyOwner() throws Exception {
        String jsonWithOwner =
                json.writeValueAsString(input("10", "Lunch"))
                        .replace("{", "{\"userId\":\"00000000-0000-0000-0000-000000000001\",");
        mvc.perform(
                        post("/transfers")
                                .header("Authorization", bearer)
                                .header("Idempotency-Key", "one")
                                .contentType("application/json")
                                .content(jsonWithOwner))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(store, coordinator);
    }

    @Test
    void retryRejectsReplacementPayload() throws Exception {
        mvc.perform(
                        post("/transfers/{id}/retry", UUID.randomUUID())
                                .header("Authorization", bearer)
                                .contentType("application/json")
                                .content("{\"amount\":20}"))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(store, coordinator);
    }
}
