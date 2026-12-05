package com.bup.account.infrastructure.controller;

import com.bup.account.application.dto.TransferRequest;
import com.bup.account.application.dto.TransferResponse;
import com.bup.account.application.exception.TransferRejectionException;
import com.bup.account.application.port.in.TransferMoneyUseCase;
import com.bup.account.support.data.TransferTestData;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.ObjectMapper;

import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@org.springframework.context.annotation.Import({com.bup.account.infrastructure.security.SecurityConfig.class, com.bup.account.support.security.TestSecurityConfiguration.class})
@WebMvcTest(TransferController.class)
class TransferControllerWebTest {
    @Autowired org.springframework.web.context.WebApplicationContext context;
    @org.junit.jupiter.api.BeforeEach
    void authenticateDefaultRequest() {
        mvc = org.springframework.test.web.servlet.setup.MockMvcBuilders.webAppContextSetup(context)
                .addFilters(context.getBean(org.springframework.security.web.FilterChainProxy.class))
                .defaultRequest(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/")
                    .header("Authorization", "Bearer " + com.bup.account.support.security.TestAuth.token(
                        com.bup.account.support.data.AccountTestData.USER_ID, false))).build();
    }
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @MockitoBean TransferMoneyUseCase transfers;

    private TransferRequest request(String amount) {
        return TransferTestData.request(amount);
    }

    @Test
    void conserva_clave_request_y_respuesta_de_transferencia() throws Exception {
        var request = request("0.0001");
        UUID operationId = UUID.fromString("00000000-0000-0000-0000-000000000301");
        when(transfers.transfer("transfer-1", request))
                .thenReturn(new TransferResponse("Transferencia completada", operationId));
        mvc.perform(post("/transfers").header("Idempotency-Key", "transfer-1")
                        .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.message").value("Transferencia completada"))
                .andExpect(jsonPath("$.operationId").value(operationId.toString()));
        verify(transfers).transfer("transfer-1", request);
    }

    @ParameterizedTest
    @ValueSource(strings = {"0", "-1", "0.00001", "1000000000000000"})
    void rechaza_importe_invalido_antes_del_servicio(String amount) throws Exception {
        mvc.perform(post("/transfers").header("Idempotency-Key", "transfer-1")
                        .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(request(amount))))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(transfers);
    }

    @Test
    void exige_clave_y_patrones_de_request() throws Exception {
        mvc.perform(post("/transfers").contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(request("1"))))
                .andExpect(status().isBadRequest());
        mvc.perform(post("/transfers").header("Idempotency-Key", "transfer-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(new TransferRequest("bad", "bad", "bad", null, null))))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(transfers);
    }

    @ParameterizedTest
    @CsvSource({"INVALID_ACCOUNT,400", "INVALID_AMOUNT,400", "ACCOUNT_BLOCKED,409", "INSUFFICIENT_FUNDS,409"})
    void conserva_codigos_de_error_y_estado_http(String code, int status) throws Exception {
        when(transfers.transfer(eq("transfer-1"), any()))
                .thenThrow(new TransferRejectionException(code, "Rechazo de transferencia"));
        mvc.perform(post("/transfers").header("Idempotency-Key", "transfer-1")
                        .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(request("1"))))
                .andExpect(status().is(status)).andExpect(jsonPath("$.status").value(status))
                .andExpect(jsonPath("$.code").value(code))
                .andExpect(jsonPath("$.message").value("Rechazo de transferencia"));
    }
}
