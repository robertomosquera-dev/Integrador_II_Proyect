package com.bup.account.infrastructure.persistence;

import com.bup.account.application.service.AccountService;
import com.bup.account.application.service.ProductService;
import com.bup.account.config.AccountIntegrationTest;
import com.bup.account.domain.model.Account;
import com.bup.account.domain.model.AccountStatus;
import com.bup.account.domain.model.Product;
import com.bup.account.domain.model.ProductStatus;
import com.bup.account.support.data.AccountTestData;
import com.bup.account.support.data.ProductTestData;
import com.bup.account.support.data.TransferTestData;
import com.bup.account.support.database.DatabaseCleaner;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import com.bup.account.domain.model.MovementDirection;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.context.transaction.BeforeTransaction;
import org.springframework.test.context.TestPropertySource;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.math.BigDecimal;
import java.util.UUID;
import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@AccountIntegrationTest
@Transactional
@TestPropertySource(properties = "spring.jpa.properties.hibernate.session_factory.statement_inspector=com.bup.account.infrastructure.persistence.MobileQueriesIT$SqlCapture")
class MobileQueriesIT {
    private static final UUID OWNER = AccountTestData.USER_ID;
    private static final UUID SOURCE = ProductTestData.PRODUCT_ID;
    private static final UUID INACTIVE = UUID.fromString("00000000-0000-0000-0000-000000000202");
    private static final UUID CLOSED = UUID.fromString("00000000-0000-0000-0000-000000000203");
    private static final UUID OTHER_PRODUCT = UUID.fromString("00000000-0000-0000-0000-000000000204");

    @Autowired AccountService accounts;
    @Autowired ProductService products;
    @Autowired JdbcTemplate jdbc;
    @Autowired DatabaseCleaner cleaner;

    @BeforeTransaction
    void cleanCommittedData() { cleaner.clean(); }

    @BeforeEach
    void setup() {
        var security = org.springframework.security.core.context.SecurityContextHolder.createEmptyContext();
        security.setAuthentication(com.bup.account.support.security.TestAuth.authentication(OWNER));
        org.springframework.security.core.context.SecurityContextHolder.setContext(security);
        var request = new MockHttpServletRequest();
        request.addHeader("X-User-Id", OWNER.toString());
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
        var owner = AccountTestData.activeAccount().status(AccountStatus.INACTIVE).build();
        var other = AccountTestData.activeAccount()
                .id(UUID.fromString("00000000-0000-0000-0000-000000000102"))
                .userId(UUID.fromString("00000000-0000-0000-0000-000000000002")).build();
        insertAccount(owner);
        insertAccount(other);
        insertProduct(ProductTestData.activeProduct().account(owner).balance(new BigDecimal("104.0000")).build());
        insertProduct(ProductTestData.activeProduct().id(INACTIVE).account(owner).status(ProductStatus.INACTIVE)
                .cip("33333333333333333333").cardNumber("3333333333333333").balance(new BigDecimal("30.1234")).build());
        insertProduct(ProductTestData.activeProduct().id(CLOSED).account(owner).status(ProductStatus.CLOSED)
                .cip("44444444444444444444").cardNumber("4444444444444444").build());
        insertProduct(ProductTestData.activeProduct().id(OTHER_PRODUCT).account(other)
                .cip(TransferTestData.DESTINATION_CIP).cardNumber(TransferTestData.DESTINATION_NUMBER)
                .balance(new BigDecimal("999.0000")).build());
        SqlCapture.statements.clear();
    }

    @AfterEach
    void clearRequest() { RequestContextHolder.resetRequestAttributes(); org.springframework.security.core.context.SecurityContextHolder.clearContext(); }

    @Test
    void resumen_incluye_dinero_inactivo_y_cuenta_cerrados_sin_mezclar_otro_usuario() {
        var summary = accounts.getSummary();
        assertThat(summary.accountId()).isEqualTo(AccountTestData.ACCOUNT_ID);
        assertThat(summary.status()).isEqualTo(AccountStatus.INACTIVE);
        assertThat(summary.currency()).isEqualTo("PEN");
        assertThat(summary.totalBalance()).isEqualByComparingTo("134.1234");
        assertThat(summary.productsCount()).isEqualTo(3);
        assertThat(summary.activeProductsCount()).isEqualTo(1);
    }

    @Test
    void historial_pagina_y_cuenta_en_postgresql_con_desempate_por_id_y_financiacion() {
        seedHistory();
        var first = products.getProductHistory(SOURCE, 0, 2);
        assertThat(first.content()).extracting(com.bup.account.application.dto.ProductMovementResponse::id)
                .containsExactly(id(405), id(404));
        assertThat(first.page()).isZero();
        assertThat(first.size()).isEqualTo(2);
        assertThat(first.totalElements()).isEqualTo(5);
        assertThat(first.totalPages()).isEqualTo(3);
        assertThat(SqlCapture.statements).anyMatch(sql -> sql.contains("account_movements")
                && (sql.contains("fetch first") || sql.contains("limit ")));
        assertThat(SqlCapture.statements).anyMatch(sql -> sql.contains("account_movements") && sql.contains("count("));

        var second = products.getProductHistory(SOURCE, 1, 2);
        assertThat(second.content()).extracting(com.bup.account.application.dto.ProductMovementResponse::id)
                .containsExactly(id(403), id(402));
        assertThat(second.page()).isEqualTo(1);
        assertThat(second.totalElements()).isEqualTo(5);
        var last = products.getProductHistory(SOURCE, 2, 2);
        assertThat(last.content()).extracting(com.bup.account.application.dto.ProductMovementResponse::id)
                .containsExactly(id(401));
        assertThat(last.content().getFirst().operationType()).isEqualTo("SANDBOX_CREDIT");
        assertThat(last.totalElements()).isEqualTo(5);
    }

    @Test
    void producto_cerrado_sin_movimientos_devuelve_pagina_vacia() {
        var page = products.getProductHistory(CLOSED, 0, 20);
        assertThat(page.content()).isEmpty();
        assertThat(page.page()).isZero();
        assertThat(page.size()).isEqualTo(20);
        assertThat(page.totalElements()).isZero();
        assertThat(page.totalPages()).isZero();
    }

    @Test
    void detalle_usa_datos_almacenados_y_moneda_del_producto() {
        seedHistory();
        jdbc.update("UPDATE products SET currency = 'USD' WHERE id = ?", SOURCE);
        var detail = products.getProductMovementDetail(SOURCE, id(502));
        assertThat(detail.id()).isEqualTo(id(402));
        assertThat(detail.operationId()).isEqualTo(id(502));
        assertThat(detail.productId()).isEqualTo(SOURCE);
        assertThat(detail.operationType()).isEqualTo("TRANSFER");
        assertThat(detail.direction()).isEqualTo(MovementDirection.DEBIT);
        assertThat(detail.amount()).isEqualByComparingTo("10.0000");
        assertThat(detail.currency()).isEqualTo("USD");
        assertThat(detail.balanceAfter()).isEqualByComparingTo("90.0000");
        assertThat(detail.counterpartyCip()).isEqualTo(TransferTestData.DESTINATION_CIP);
        assertThat(detail.description()).isEqualTo("Movimiento registrado");
        assertThat(detail.createdAt()).isEqualTo(LocalDateTime.of(2026, 1, 2, 10, 0));
        var funding = products.getProductMovementDetail(SOURCE, id(501));
        assertThat(funding.counterpartyCip()).isNull();
        assertThat(funding.description()).isNull();
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void operacion_de_otro_producto_no_es_el_detalle_solicitado(boolean otherOwner) {
        seedHistory();
        UUID productId = otherOwner ? SOURCE : INACTIVE;
        UUID operationId = otherOwner ? id(506) : id(501);
        assertThatThrownBy(() -> products.getProductMovementDetail(productId, operationId))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Movement not found for product: " + productId + " and operation: " + operationId);
    }

    private void seedHistory() {
        insertMovement(401, SOURCE, "SANDBOX_CREDIT", "CREDIT", "100", "100", "2026-01-01T10:00:00");
        insertMovement(402, SOURCE, "TRANSFER", "DEBIT", "10", "90", "2026-01-02T10:00:00");
        insertMovement(403, SOURCE, "TRANSFER", "CREDIT", "5", "95", "2026-01-02T10:00:00");
        insertMovement(404, SOURCE, "SANDBOX_CREDIT", "CREDIT", "10", "105", "2026-01-03T10:00:00");
        insertMovement(405, SOURCE, "TRANSFER", "DEBIT", "1", "104", "2026-01-04T10:00:00");
        insertMovement(406, OTHER_PRODUCT, "SANDBOX_CREDIT", "CREDIT", "999", "999", "2026-01-05T10:00:00");
    }

    private void insertMovement(int number, UUID product, String type, String direction,
                                String amount, String balance, String date) {
        jdbc.update("""
                INSERT INTO account_movements(id, product_id, operation_id, operation_type, direction,
                    amount, balance_after, counterparty_cip, description, created_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, id(number), product, id(number + 100), type, direction, new BigDecimal(amount),
                new BigDecimal(balance), "TRANSFER".equals(type) ? TransferTestData.DESTINATION_CIP : null,
                "TRANSFER".equals(type) ? "Movimiento registrado" : null, LocalDateTime.parse(date));
    }

    private static UUID id(int number) {
        return UUID.fromString("00000000-0000-0000-0000-" + "%012d".formatted(number));
    }

    public static class SqlCapture implements org.hibernate.resource.jdbc.spi.StatementInspector {
        static final List<String> statements = new java.util.concurrent.CopyOnWriteArrayList<>();

        @Override
        public String inspect(String sql) {
            statements.add(sql.toLowerCase(java.util.Locale.ROOT));
            return sql;
        }
    }

    private void insertAccount(Account account) {
        jdbc.update("""
                INSERT INTO accounts(id, user_id, owner_full_name, status, opened_at, created_at, updated_at)
                VALUES (?, ?, ?, ?, ?, now(), now())
                """, account.getId(), account.getUserId(), account.getOwnerFullName(), account.getStatus().name(), account.getOpenedAt());
    }

    private void insertProduct(Product product) {
        jdbc.update("""
                INSERT INTO products(id, account_id, type, alias, balance, currency, status, cip, card_number,
                    opened_at, created_at, updated_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, now(), now())
                """, product.getId(), product.getAccount().getId(), product.getType().name(), product.getAlias(),
                product.getBalance(), product.getCurrency(), product.getStatus().name(), product.getCip(),
                product.getCardNumber(), product.getOpenedAt());
    }
}
