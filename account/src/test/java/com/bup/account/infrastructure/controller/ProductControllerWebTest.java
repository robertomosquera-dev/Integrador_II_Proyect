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

@WebMvcTest(ProductController.class)
class ProductControllerWebTest {
    private static final UUID PRODUCT_ID = UUID.fromString("00000000-0000-0000-0000-000000000201");
    private static final String CIP = "11111111111111111111";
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

    @Test
    void alta_serializa_producto_sin_exponer_numero_de_tarjeta() throws Exception {
        var request = ProductTestData.createRequest(ProductType.SAVINGS, "Ahorros");
        when(create.createProduct(request)).thenReturn(new ProductResponse(PRODUCT_ID, ProductType.SAVINGS,
                "Ahorros", BigDecimal.ZERO, "PEN", ProductStatus.ACTIVE, CIP));
        mvc.perform(post("/products").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"type\":\"SAVINGS\",\"alias\":\"Ahorros\"}"))
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", "http://localhost/products/" + PRODUCT_ID))
                .andExpect(jsonPath("$.cip").value(CIP))
                .andExpect(jsonPath("$.balance").value(0))
                .andExpect(jsonPath("$.cardNumber").doesNotExist());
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
