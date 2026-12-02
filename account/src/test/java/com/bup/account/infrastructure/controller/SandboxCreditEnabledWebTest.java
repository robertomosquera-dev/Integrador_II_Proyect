package com.bup.account.infrastructure.controller;

import com.bup.account.application.port.in.CreditProductUseCase;
import com.bup.account.infrastructure.security.SecurityConfig;
import com.bup.account.support.security.TestAuth;
import com.bup.account.support.security.TestSecurityConfiguration;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(value = SandboxCreditController.class, properties = "account.sandbox-credit.enabled=true")
@Import({SecurityConfig.class, TestSecurityConfiguration.class})
class SandboxCreditEnabledWebTest {
    @Autowired MockMvc mvc;
    @MockitoBean CreditProductUseCase credit;

    @Test
    void enabled_sandbox_still_requires_admin_permission() throws Exception {
        mvc.perform(post("/admin/products/{id}/credit", UUID.randomUUID())
                        .with(TestAuth.user(UUID.randomUUID())).contentType("application/json")
                        .content("{\"amount\":10}"))
                .andExpect(status().isForbidden());
        mvc.perform(post("/admin/products/{id}/credit", UUID.randomUUID())
                        .contentType("application/json").content("{\"amount\":10}"))
                .andExpect(status().isUnauthorized());
    }
}
