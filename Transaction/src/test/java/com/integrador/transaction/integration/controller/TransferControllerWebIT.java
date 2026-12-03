package com.integrador.transaction.integration.controller;

import static com.integrador.transaction.provider.TransferTestData.input;

import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.integrador.transaction.service.TransferService;
import com.integrador.transaction.controller.TransferController;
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
    TransferControllerWebIT.MvcSecurity.class
})
class TransferControllerWebIT {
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
    @MockitoBean TransferService coordinator;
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
        verifyNoInteractions(coordinator);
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
        verifyNoInteractions(coordinator);
    }

    @Test
    void retryRejectsReplacementPayload() throws Exception {
        mvc.perform(
                        post("/transfers/{id}/retry", UUID.randomUUID())
                                .header("Authorization", bearer)
                                .contentType("application/json")
                                .content("{\"amount\":20}"))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(coordinator);
    }

    @Test
    void recentDefaultsFieldsAndAuthenticatedOwnerIgnoreForgedHeaders() throws Exception {
        UUID owner = UUID.randomUUID();
        String token = TestAuth.token(owner, false);
        var recent = new com.integrador.transaction.dto.RecentRecipient(
                "33333333333333333333", "2222222222222222", "Sergio Pérez",
                java.time.Instant.parse("2026-12-02T18:30:00Z"), true);
        org.mockito.Mockito.when(coordinator.recentRecipients(owner, 10, token)).thenReturn(java.util.List.of(recent));
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/transfers/recipients/recent")
                .header("Authorization", "Bearer " + token).header("X-User-Id", UUID.randomUUID())
                .header("X-Principal-Type", "admin"))
                .andExpect(status().isOk())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.content().json(json.writeValueAsString(java.util.List.of(recent))));
        org.mockito.Mockito.verify(coordinator).recentRecipients(owner, 10, token);
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(ints = {1, 20})
    void recentAcceptsLimitsAndEmptyList(int limit) throws Exception {
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/transfers/recipients/recent")
                .param("limit", String.valueOf(limit)).header("Authorization", bearer))
                .andExpect(status().isOk())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.content().json("[]"));
        org.mockito.Mockito.verify(coordinator).recentRecipients(org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.eq(limit), org.mockito.ArgumentMatchers.anyString());
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings = {"0", "21", "-1", "abc"})
    void recentRejectsInvalidLimit(String limit) throws Exception {
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/transfers/recipients/recent")
                .param("limit", limit).header("Authorization", bearer)).andExpect(status().isBadRequest());
        verifyNoInteractions(coordinator);
    }

    @Test
    void recentRequiresUserAndReadPermission() throws Exception {
        var get = org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/transfers/recipients/recent");
        mvc.perform(get).andExpect(status().isUnauthorized());
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/transfers/recipients/recent")
                .header("Authorization", "Bearer " + TestAuth.token(UUID.randomUUID(), true)))
                .andExpect(status().isForbidden());
        String noRead = TestAuth.token(UUID.randomUUID(), "user", java.util.List.of("users.update"), java.util.Map.of(), TestAuth.KEYS);
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/transfers/recipients/recent")
                .header("Authorization", "Bearer " + noRead)).andExpect(status().isForbidden());
        verifyNoInteractions(coordinator);
    }
}
