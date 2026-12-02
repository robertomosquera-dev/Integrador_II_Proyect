package com.bup.account.infrastructure.controller;

import com.bup.account.application.dto.PageResponse;
import com.bup.account.application.port.in.ChangeAccountStatusUseCase;
import com.bup.account.application.port.in.CreditProductUseCase;
import com.bup.account.application.port.in.GetAccountByUserUseCase;
import com.bup.account.application.port.in.GetTransactionsUseCase;
import com.bup.account.infrastructure.security.AdminAccessGuard;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(value = AdminController.class, properties = "ACCOUNT_ADMIN_TOKEN=test-admin-secret")
@Import(AdminAccessGuard.class)
class AdminControllerWebTest {
    @Autowired MockMvc mvc;
    @MockitoBean CreditProductUseCase credit;
    @MockitoBean GetTransactionsUseCase transactions;
    @MockitoBean GetAccountByUserUseCase account;
    @MockitoBean ChangeAccountStatusUseCase statusChange;

    @Test
    void rechaza_credencial_ausente_o_incorrecta_antes_de_consultar() throws Exception {
        mvc.perform(get("/admin/transactions")).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value("Administrative permission required"));
        mvc.perform(get("/admin/transactions").header("X-Admin-Token", "incorrect"))
                .andExpect(status().isForbidden());
        verifyNoInteractions(transactions);
    }

    @Test
    void pagina_y_filtros_se_transmiten_al_caso_de_uso() throws Exception {
        when(transactions.getTransactions(eq(new BigDecimal("10")), eq(new BigDecimal("20")), any()))
                .thenReturn(new PageResponse<>(List.of(), 0, 20, 0, 0));
        mvc.perform(get("/admin/transactions").header("X-Admin-Token", "test-admin-secret")
                        .param("minAmount", "10").param("maxAmount", "20"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.content").isArray())
                .andExpect(jsonPath("$.size").value(20)).andExpect(jsonPath("$.totalElements").value(0));
        var pageable = ArgumentCaptor.forClass(Pageable.class);
        verify(transactions).getTransactions(eq(new BigDecimal("10")), eq(new BigDecimal("20")), pageable.capture());
        assertThat(pageable.getValue().getPageSize()).isEqualTo(20);
        assertThat(pageable.getValue().getSort().getOrderFor("createdAt").getDirection()).isEqualTo(Sort.Direction.DESC);
    }

    @Test
    void cambio_administrativo_exige_correo_del_titular() throws Exception {
        UUID id = UUID.fromString("00000000-0000-0000-0000-000000000001");
        mvc.perform(patch("/admin/users/{user}/accounts/{account}/status", id, id)
                        .header("X-Admin-Token", "test-admin-secret").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"SUSPENDED\",\"reason\":\"Revision\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Account owner email is required"));
        verifyNoInteractions(statusChange);
    }

    @Test
    void abono_invalido_no_invoca_servicio() throws Exception {
        mvc.perform(post("/admin/products/{id}/credit", "00000000-0000-0000-0000-000000000201")
                        .header("X-Admin-Token", "test-admin-secret").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amount\":0}"))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(credit);
    }
}
