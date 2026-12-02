package com.bup.account.infrastructure.controller;

import com.bup.account.application.dto.AccountResponse;
import com.bup.account.application.dto.StatusChangeResponse;
import com.bup.account.application.dto.UpdateAccountStatusRequest;
import com.bup.account.application.port.in.ChangeAccountStatusUseCase;
import com.bup.account.application.port.in.CreateAccountUseCase;
import com.bup.account.application.port.in.GetAccountStatusHistoryUseCase;
import com.bup.account.domain.model.AccountStatus;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;
import java.util.UUID;

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(AccountController.class)
class AccountControllerWebTest {
    private static final UUID ACCOUNT_ID = UUID.fromString("00000000-0000-0000-0000-000000000101");
    private static final UUID USER_ID = UUID.fromString("00000000-0000-0000-0000-000000000001");

    @Autowired MockMvc mvc;
    @MockitoBean CreateAccountUseCase create;
    @MockitoBean ChangeAccountStatusUseCase changeStatus;
    @MockitoBean GetAccountStatusHistoryUseCase history;

    @Test
    void alta_sin_body_devuelve_cuenta_y_location() throws Exception {
        when(create.createAccount()).thenReturn(AccountResponse.builder()
                .id(ACCOUNT_ID).userId(USER_ID).status(AccountStatus.ACTIVE).products(List.of()).build());

        mvc.perform(post("/accounts"))
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", "http://localhost/accounts/" + ACCOUNT_ID))
                .andExpect(jsonPath("$.id").value(ACCOUNT_ID.toString()))
                .andExpect(jsonPath("$.userId").value(USER_ID.toString()))
                .andExpect(jsonPath("$.status").value("ACTIVE"));
        verify(create).createAccount();
    }

    @Test
    void deserializa_cambio_de_estado_y_devuelve_mensaje() throws Exception {
        var request = new UpdateAccountStatusRequest(AccountStatus.INACTIVE, "Pausa voluntaria");
        when(changeStatus.changeStatusInactiveByUser(ACCOUNT_ID, request))
                .thenReturn(new StatusChangeResponse("Estado actualizado"));

        mvc.perform(patch("/accounts/{id}/status", ACCOUNT_ID).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"INACTIVE\",\"reason\":\"Pausa voluntaria\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.message").value("Estado actualizado"));
        verify(changeStatus).changeStatusInactiveByUser(ACCOUNT_ID, request);
    }

    @ParameterizedTest
    @ValueSource(strings = {"{}", "{\"status\":\"ACTIVE\",\"reason\":\" \"}",
            "{\"status\":\"UNKNOWN\",\"reason\":\"Motivo\"}", "{"})
    void request_invalido_no_invoca_el_servicio(String body) throws Exception {
        mvc.perform(patch("/accounts/{id}/status", ACCOUNT_ID)
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(changeStatus);
    }

    @Test
    void historial_inexistente_conserva_error_400() throws Exception {
        when(history.getStatusHistory(ACCOUNT_ID)).thenThrow(new IllegalArgumentException("Account not found"));
        mvc.perform(get("/accounts/{id}/status-history", ACCOUNT_ID))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.message").value("Account not found"));
    }

    @Test
    void uuid_invalido_no_invoca_historial() throws Exception {
        mvc.perform(get("/accounts/not-a-uuid/status-history")).andExpect(status().isBadRequest());
        verifyNoInteractions(history);
    }
}
