package com.bup.account.infrastructure.controller;

import com.bup.account.application.dto.DestinationProductResponse;
import com.bup.account.application.dto.ProductResponse;
import com.bup.account.application.port.in.ChangeProductStatusUseCase;
import com.bup.account.application.port.in.CreateProductUseCase;
import com.bup.account.application.port.in.FindDestinationProductUseCase;
import com.bup.account.application.port.in.GenerateProductQrUseCase;
import com.bup.account.application.port.in.GetProductMovementsUseCase;
import com.bup.account.application.port.in.GetProductUseCase;
import com.bup.account.application.port.in.GetProductsUseCase;
import com.bup.account.application.port.in.UpdateProductAliasUseCase;
import com.bup.account.application.port.in.ValidProductUseCase;
import com.bup.account.domain.model.ProductStatus;
import com.bup.account.domain.model.ProductType;
import com.bup.account.support.data.ProductTestData;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.util.UUID;

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@org.springframework.context.annotation.Import({com.bup.account.infrastructure.security.SecurityConfig.class, com.bup.account.support.security.TestSecurityConfiguration.class})
@WebMvcTest(ProductController.class)
class ProductControllerWebTest {
    private static final UUID PRODUCT_ID = UUID.fromString("00000000-0000-0000-0000-000000000201");
    private static final String CIP = "11111111111111111111";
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
    @MockitoBean CreateProductUseCase create;
    @MockitoBean GetProductsUseCase list;
    @MockitoBean GetProductUseCase detail;
    @MockitoBean FindDestinationProductUseCase destination;
    @MockitoBean GetProductMovementsUseCase movements;
    @MockitoBean UpdateProductAliasUseCase alias;
    @MockitoBean ValidProductUseCase valid;
    @MockitoBean GenerateProductQrUseCase qr;
    @MockitoBean ChangeProductStatusUseCase changeStatus;
    @MockitoBean com.bup.account.application.port.in.GetProductHistoryUseCase history;
    @MockitoBean com.bup.account.application.port.in.GetProductMovementDetailUseCase movementDetail;

    @Test
    void detalle_de_movimiento_enlaza_producto_y_operacion_en_la_ruta() throws Exception {
        UUID operationId = UUID.fromString("00000000-0000-0000-0000-000000000501");
        when(movementDetail.getProductMovementDetail(PRODUCT_ID, operationId))
                .thenReturn(new com.bup.account.application.dto.ProductMovementDetailResponse(
                        UUID.fromString("00000000-0000-0000-0000-000000000401"), operationId, PRODUCT_ID,
                        "SANDBOX_CREDIT", com.bup.account.domain.model.MovementDirection.CREDIT,
                        BigDecimal.TEN, "PEN", BigDecimal.TEN, null, null,
                        java.time.LocalDateTime.of(2026, 1, 1, 10, 0)));
        mvc.perform(get("/products/{productId}/movements/{operationId}", PRODUCT_ID, operationId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.productId").value(PRODUCT_ID.toString()))
                .andExpect(jsonPath("$.operationId").value(operationId.toString()))
                .andExpect(jsonPath("$.operationType").value("SANDBOX_CREDIT"));
        verify(movementDetail).getProductMovementDetail(PRODUCT_ID, operationId);
    }

    @ParameterizedTest
    @ValueSource(strings = {"history", "detail"})
    void consultas_de_producto_ajeno_conservan_error_409(String query) throws Exception {
        var denied = new IllegalStateException("Product does not belong to the current user");
        UUID operationId = UUID.fromString("00000000-0000-0000-0000-000000000501");
        if ("history".equals(query)) {
            when(history.getProductHistory(PRODUCT_ID, 0, 20)).thenThrow(denied);
        } else {
            when(movementDetail.getProductMovementDetail(PRODUCT_ID, operationId)).thenThrow(denied);
        }
        String path = "history".equals(query) ? "/products/" + PRODUCT_ID + "/history"
                : "/products/" + PRODUCT_ID + "/movements/" + operationId;
        mvc.perform(get(path)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value(409))
                .andExpect(jsonPath("$.message").value(denied.getMessage()));
    }

    @Test
    void historial_paginado_aplica_valores_por_defecto() throws Exception {
        when(history.getProductHistory(PRODUCT_ID, 0, 20))
                .thenReturn(new com.bup.account.application.dto.PageResponse<>(java.util.List.of(), 0, 20, 0, 0));
        mvc.perform(get("/products/{id}/history", PRODUCT_ID))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content").isEmpty())
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.size").value(20))
                .andExpect(jsonPath("$.totalElements").value(0))
                .andExpect(jsonPath("$.totalPages").value(0));
        verify(history).getProductHistory(PRODUCT_ID, 0, 20);
    }

    @ParameterizedTest
    @CsvSource({"-1,20", "0,0", "0,-1", "0,101"})
    void historial_rechaza_pagina_fuera_de_rango(int page, int size) throws Exception {
        mvc.perform(get("/products/{id}/history", PRODUCT_ID)
                        .param("page", Integer.toString(page)).param("size", Integer.toString(size)))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(history);
    }

    @ParameterizedTest
    @ValueSource(ints = {1, 100})
    void historial_acepta_ambos_limites_de_size(int size) throws Exception {
        when(history.getProductHistory(PRODUCT_ID, 0, size))
                .thenReturn(new com.bup.account.application.dto.PageResponse<>(java.util.List.of(), 0, size, 0, 0));
        mvc.perform(get("/products/{id}/history", PRODUCT_ID).param("size", Integer.toString(size)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.size").value(size));
        verify(history).getProductHistory(PRODUCT_ID, 0, size);
    }

    @Test
    void alta_serializa_numero_necesario_para_iniciar_transferencia() throws Exception {
        var request = ProductTestData.createRequest(ProductType.SAVINGS, "Ahorros");
        when(create.createProduct(request)).thenReturn(new ProductResponse(PRODUCT_ID, ProductType.SAVINGS,
                "Ahorros", BigDecimal.ZERO, "PEN", ProductStatus.ACTIVE, CIP, "1234567890123456"));
        mvc.perform(post("/products").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"type\":\"SAVINGS\",\"alias\":\"Ahorros\"}"))
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", "http://localhost/products/" + PRODUCT_ID))
                .andExpect(jsonPath("$.cip").value(CIP))
                .andExpect(jsonPath("$.balance").value(0))
                .andExpect(jsonPath("$.cardNumber").value(org.hamcrest.Matchers.matchesRegex("\\d{16}")));
        verify(create).createProduct(request);
    }

    @ParameterizedTest
    @ValueSource(strings = {"{}", "{\"type\":\"SAVINGS\",\"alias\":\" \"}",
            "{\"type\":\"INVALID\",\"alias\":\"Ahorros\"}"})
    void alta_invalida_no_invoca_servicio(String body) throws Exception {
        mvc.perform(post("/products").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(create);
    }

    @Test
    void valida_longitud_alias_y_estado_requerido() throws Exception {
        mvc.perform(patch("/products/{id}/alias", PRODUCT_ID).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"alias\":\"" + "a".repeat(256) + "\"}"))
                .andExpect(status().isBadRequest());
        mvc.perform(patch("/products/{id}/status", PRODUCT_ID).contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(alias, changeStatus);
    }

    @Test
    void destinatario_y_qr_conservan_sus_tipos_de_respuesta() throws Exception {
        when(destination.findDestinationByCip(CIP))
                .thenReturn(new DestinationProductResponse(CIP, "1111111111111111", "Titular Prueba"));
        byte[] png = {1, 2, 3}; // Solo comprueba transporte; ZXing ya tiene su prueba real.
        when(qr.generateQr(CIP)).thenReturn(png);
        mvc.perform(get("/products/destinations/{cip}", CIP))
                .andExpect(status().isOk()).andExpect(jsonPath("$.ownerFullName").value("Titular Prueba"))
                .andExpect(jsonPath("$.destinationAccountNumber").value("1111111111111111"))
                .andExpect(jsonPath("$.balance").doesNotExist());
        mvc.perform(get("/products/destinations/{cip}/qr", CIP))
                .andExpect(status().isOk()).andExpect(content().contentType(MediaType.IMAGE_PNG))
                .andExpect(content().bytes(png));
    }

    @Test
    void detalle_ajeno_conserva_conflicto_y_mensaje() throws Exception {
        when(detail.getProduct(PRODUCT_ID)).thenThrow(new IllegalStateException("Product does not belong to the current user"));
        mvc.perform(get("/products/{id}", PRODUCT_ID)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("Product does not belong to the current user"));
    }
}
