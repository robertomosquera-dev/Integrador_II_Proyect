package com.bup.account.infrastructure.controller;

import com.bup.account.application.dto.*;
import com.bup.account.application.port.in.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Max;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.util.UriComponentsBuilder;

import java.net.URI;
import java.util.List;
import java.util.UUID;


@RestController
@RequestMapping("/products")
@RequiredArgsConstructor
public class ProductController {

    private final CreateProductUseCase createProductUseCase;

    private final GetProductsUseCase getProductsUseCase;

    private final GetProductUseCase getProductUseCase;

    private final FindDestinationProductUseCase findDestinationProductUseCase;

    private final GetProductMovementsUseCase getProductMovementsUseCase;

    private final UpdateProductAliasUseCase updateProductAliasUseCase;

    private final ValidProductUseCase validProductUseCase;

    private final GenerateProductQrUseCase generateProductQrUseCase;

    private final ChangeProductStatusUseCase changeProductStatusUseCase;

    private final GetProductHistoryUseCase getProductHistoryUseCase;

    private final GetProductMovementDetailUseCase getProductMovementDetailUseCase;

    @PostMapping
    public ResponseEntity<ProductResponse> create(@Valid @RequestBody CreateProductRequest request,
                                                  UriComponentsBuilder uriBuilder) {

        ProductResponse response = createProductUseCase.createProduct(request);

        URI location = uriBuilder.path("/products/{id}")
                .buildAndExpand(response.id())
                .toUri();

        return ResponseEntity.created(location).body(response);
    }

    @GetMapping
    public ResponseEntity<List<ProductResponse>> findAll() {
        return ResponseEntity.ok(getProductsUseCase.getProducts());
    }

    /** Datos publicos minimos para confirmar un destinatario antes de transferir por CIP. */
    @GetMapping("/destinations/{cip}")
    public ResponseEntity<DestinationProductResponse> findDestination(@PathVariable String cip) {
        return ResponseEntity.ok(findDestinationProductUseCase.findDestinationByCip(cip));
    }

    @GetMapping(value = "/destinations/{cip}/qr", produces = MediaType.IMAGE_PNG_VALUE)
    public ResponseEntity<byte[]> generateQr(@PathVariable String cip) {
        return ResponseEntity.ok().contentType(MediaType.IMAGE_PNG)
                .body(generateProductQrUseCase.generateQr(cip));
    }

    /** Detalle de un producto propio: sobre todo, cuanto saldo tiene disponible. */
    @GetMapping("/{productId}")
    public ResponseEntity<ProductResponse> findOne(@PathVariable UUID productId) {
        return ResponseEntity.ok(getProductUseCase.getProduct(productId));
    }

    /** Historial del producto, del movimiento mas reciente al mas antiguo. */
    @GetMapping("/{productId}/movements")
    public ResponseEntity<List<ProductMovementResponse>> findMovements(@PathVariable UUID productId) {
        return ResponseEntity.ok(getProductMovementsUseCase.getProductMovements(productId));
    }

    @GetMapping("/{productId}/history")
    public ResponseEntity<PageResponse<ProductMovementResponse>> history(@PathVariable UUID productId,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return ResponseEntity.ok(getProductHistoryUseCase.getProductHistory(productId, page, size));
    }

    @GetMapping("/{productId}/movements/{operationId}")
    public ResponseEntity<ProductMovementDetailResponse> movementDetail(@PathVariable UUID productId,
            @PathVariable UUID operationId) {
        return ResponseEntity.ok(getProductMovementDetailUseCase.getProductMovementDetail(productId, operationId));
    }

    @PostMapping("/valid-product")
    public ResponseEntity<Boolean> validProduct(@Valid @RequestBody ValidProductRequest request) {
        return ResponseEntity.ok(validProductUseCase.validProduct(request));
    }

    @PatchMapping("/{productId}/alias")
    public ResponseEntity<ProductResponse> updateAlias(@PathVariable UUID productId,
                                                       @Valid @RequestBody UpdateProductAliasRequest request) {
        return ResponseEntity.ok(updateProductAliasUseCase.updateAlias(productId, request));
    }

    @PatchMapping("/{productId}/status")
    public ResponseEntity<ProductResponse> changeStatus(@PathVariable UUID productId,
                                                        @Valid @RequestBody UpdateProductStatusRequest request) {
        return ResponseEntity.ok(changeProductStatusUseCase.changeStatus(productId, request));
    }
}
