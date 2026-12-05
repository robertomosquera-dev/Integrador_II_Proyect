package com.bup.account.infrastructure.controller;

import com.bup.account.application.dto.PageResponse;
import com.bup.account.application.dto.ProductMovementResponse;
import com.bup.account.application.service.ProductService;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.util.UUID;
import org.springframework.web.bind.annotation.*;

/** HTTP recovery for the selected product in the administrative Account view. */
@RestController
@RequestMapping("/admin/users/{userId}/products/{productId}/history")
public class AdminMovementHistoryController {
    private final ProductService products;

    public AdminMovementHistoryController(ProductService products) {
        this.products = products;
    }

    @GetMapping
    public PageResponse<ProductMovementResponse> history(@PathVariable UUID userId, @PathVariable UUID productId,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return products.getObservedProductHistory(userId, productId, page, size);
    }
}
