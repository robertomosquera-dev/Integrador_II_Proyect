package com.bup.account.infrastructure.controller;

import com.bup.account.application.dto.CreditProductRequest;
import com.bup.account.application.dto.ProductResponse;
import com.bup.account.application.port.in.CreditProductUseCase;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/** Abono manual exclusivo para desarrollo y pruebas, habilitado explícitamente por configuración. */
@RestController
@RequestMapping("/admin/products")
@RequiredArgsConstructor
@ConditionalOnProperty(prefix = "account.sandbox-credit", name = "enabled", havingValue = "true")
public class SandboxCreditController {
    private final CreditProductUseCase creditProductUseCase;

    @PostMapping("/{productId}/credit")
    public ResponseEntity<ProductResponse> credit(@PathVariable UUID productId,
                                                  @Valid @RequestBody CreditProductRequest request) {
        return ResponseEntity.ok(creditProductUseCase.creditProduct(productId, request));
    }
}
