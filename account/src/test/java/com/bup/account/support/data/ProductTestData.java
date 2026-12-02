package com.bup.account.support.data;

import com.bup.account.application.dto.CreateProductRequest;
import com.bup.account.domain.model.Product;
import com.bup.account.domain.model.ProductStatus;
import com.bup.account.domain.model.ProductType;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;

public final class ProductTestData {
    public static final UUID PRODUCT_ID = UUID.fromString("00000000-0000-0000-0000-000000000201");

    private ProductTestData() { }

    public static Product.ProductBuilder activeProduct() {
        return Product.builder().id(PRODUCT_ID).account(AccountTestData.activeAccount().build())
                .type(ProductType.SAVINGS).alias("Mis ahorros").balance(BigDecimal.ZERO).currency("PEN")
                .status(ProductStatus.ACTIVE).cip(TransferTestData.SOURCE_CIP)
                .cardNumber(TransferTestData.SOURCE_NUMBER).openedAt(LocalDateTime.of(2026, 1, 1, 10, 0));
    }

    public static CreateProductRequest createRequest(ProductType type, String alias) {
        return new CreateProductRequest(type, alias);
    }
}
