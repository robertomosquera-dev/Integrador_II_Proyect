package com.bup.account.infrastructure.controller;

import com.bup.account.application.dto.AccountResponse;
import com.bup.account.application.dto.PageResponse;
import com.bup.account.application.port.in.ChangeAccountStatusUseCase;
import com.bup.account.application.port.in.GetAccountByUserUseCase;
import com.bup.account.application.port.in.GetTransactionsUseCase;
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
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@org.springframework.context.annotation.Import({com.bup.account.infrastructure.security.SecurityConfig.class, com.bup.account.support.security.TestSecurityConfiguration.class})
@WebMvcTest(AdminController.class)

class AdminControllerWebTest {
    @Autowired MockMvc mvc;
    @MockitoBean GetTransactionsUseCase transactions;
    @MockitoBean GetAccountByUserUseCase account;
    @MockitoBean ChangeAccountStatusUseCase statusChange;

    @Test
    void rechaza_credencial_ausente_o_incorrecta_antes_de_consultar() throws Exception {
        mvc.perform(get("/admin/transactions")).andExpect(status().isUnauthorized())
;
        mvc.perform(get("/admin/transactions").header("X-Admin-Token", "incorrect"))
                .andExpect(status().isUnauthorized());
        verifyNoInteractions(transactions);
    }

    @Test
    void pagina_y_filtros_se_transmiten_al_caso_de_uso() throws Exception {
        when(transactions.getTransactions(eq(new BigDecimal("10")), eq(new BigDecimal("20")), any()))
                .thenReturn(new PageResponse<>(List.of(), 0, 20, 0, 0));
        mvc.perform(get("/admin/transactions").with(com.bup.account.support.security.TestAuth.admin())
                        .param("minAmount", "10").param("maxAmount", "20"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.content").isArray())
                .andExpect(jsonPath("$.size").value(20)).andExpect(jsonPath("$.totalElements").value(0));
        var pageable = ArgumentCaptor.forClass(Pageable.class);
        verify(transactions).getTransactions(eq(new BigDecimal("10")), eq(new BigDecimal("20")), pageable.capture());
        assertThat(pageable.getValue().getPageSize()).isEqualTo(20);
        assertThat(pageable.getValue().getSort().getOrderFor("createdAt").getDirection()).isEqualTo(Sort.Direction.DESC);
    }

    @Test
    void consulta_admin_separa_el_subject_del_admin_del_usuario_objetivo() throws Exception {
        UUID adminId = UUID.fromString("00000000-0000-0000-0000-000000000010");
        UUID ownerId = UUID.fromString("00000000-0000-0000-0000-000000000099");
        when(account.getAccountByUserId(ownerId)).thenReturn(null);

        mvc.perform(get("/admin/users/{userId}/account", ownerId)
                        .with(com.bup.account.support.security.TestAuth.admin(adminId)))
                .andExpect(status().isOk());

        verify(account).getAccountByUserId(ownerId);
    }

    @Test
    void cambio_administrativo_exige_correo_del_titular() throws Exception {
        UUID id = UUID.fromString("00000000-0000-0000-0000-000000000001");
        mvc.perform(patch("/admin/users/{user}/accounts/{account}/status", id, id)
                        .with(com.bup.account.support.security.TestAuth.admin()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"SUSPENDED\",\"reason\":\"Revision\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Account owner email is required"));
        verifyNoInteractions(statusChange);
    }

}
