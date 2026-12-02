package com.bup.account.support.transfer;

import com.bup.account.application.dto.TransferRequest;
import com.bup.account.application.service.AccountService;
import com.bup.account.application.service.TransferService;
import com.bup.account.support.data.AccountTestData;
import com.bup.account.support.data.TransferTestData;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;

/** Real account/funding setup and committed ledger observations, shared by block 1 ITs. */
public final class TransferLedgerFixture {
    public static final UUID OWNER = AccountTestData.USER_ID;
    public static final UUID OTHER = UUID.fromString("00000000-0000-0000-0000-000000000002");

    private final JdbcTemplate jdbc;
    private final TransactionTemplate observation;
    private final AccountService accounts;
    private final TransferService transfers;
    private ProductRef source;
    private ProductRef destination;

    public TransferLedgerFixture(JdbcTemplate jdbc, PlatformTransactionManager transactions,
                                 AccountService accounts, TransferService transfers) {
        this.jdbc = jdbc;
        this.accounts = accounts;
        this.transfers = transfers;
        observation = new TransactionTemplate(transactions);
        observation.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        observation.setReadOnly(true);
    }

    public void openAndFund() {
        asUser(OWNER, accounts::createAccount);
        asUser(OTHER, accounts::createAccount);
        source = product(OWNER);
        destination = product(OTHER);
        transfers.creditProduct(source.id(), TransferTestData.creditRequest("100.0000"));
        transfers.creditProduct(destination.id(), TransferTestData.creditRequest("20.0000"));
    }

    private ProductRef product(UUID user) {
        return jdbc.queryForObject("""
                SELECT p.id, p.cip, p.card_number FROM products p
                JOIN accounts a ON a.id = p.account_id WHERE a.user_id = ?
                """, (rs, row) -> new ProductRef(rs.getObject("id", UUID.class), rs.getString("cip"),
                rs.getString("card_number")), user);
    }

    public ProductRef source() { return source; }
    public ProductRef destination() { return destination; }

    public TransferRequest request(String amount) {
        return TransferTestData.request(source.number(), destination.cip(), destination.number(), amount);
    }

    public TransferRequest reverseRequest(String amount) {
        return TransferTestData.request(destination.number(), source.cip(), source.number(), amount);
    }

    public static <T> T asUser(UUID user, Supplier<T> operation) {
        var previous = RequestContextHolder.getRequestAttributes();
        var previousSecurity = org.springframework.security.core.context.SecurityContextHolder.getContext();
        var security = org.springframework.security.core.context.SecurityContextHolder.createEmptyContext();
        security.setAuthentication(com.bup.account.support.security.TestAuth.authentication(user));
        org.springframework.security.core.context.SecurityContextHolder.setContext(security);
        var request = new MockHttpServletRequest();
        request.addHeader("X-User-Id", user.toString());
        request.addHeader("X-User-Email", "owner@example.test");
        request.addHeader("X-User-Full-Name", "Titular Prueba");
        var attributes = new ServletRequestAttributes(request);
        RequestContextHolder.setRequestAttributes(attributes);
        try {
            return operation.get();
        } finally {
            org.springframework.security.core.context.SecurityContextHolder.setContext(previousSecurity);
            attributes.requestCompleted();
            if (previous == null) RequestContextHolder.resetRequestAttributes();
            else RequestContextHolder.setRequestAttributes(previous);
        }
    }

    /** A new transaction/connection observes only the completed service invocation. */
    public Snapshot snapshot() {
        return observation.execute(status -> new Snapshot(
                jdbc.queryForList("SELECT id, balance FROM products ORDER BY id"),
                jdbc.query("""
                        SELECT product_id, operation_id, operation_type, direction, amount, balance_after
                        FROM account_movements ORDER BY created_at, id
                        """, (rs, row) -> new Movement(rs.getObject("product_id", UUID.class),
                        rs.getObject("operation_id", UUID.class), rs.getString("operation_type"),
                        rs.getString("direction"), rs.getBigDecimal("amount"), rs.getBigDecimal("balance_after"))),
                jdbc.queryForList("SELECT * FROM transfer_execution ORDER BY idempotency_key"),
                jdbc.queryForList("""
                        SELECT id, event_type, correlation_id, payload::text, published_at
                        FROM account_event_outbox ORDER BY id
                        """)));
    }

    public void assertLedger(Snapshot snapshot) {
        // Reconstruct each balance chain without relying on timestamp ordering between threads.
        for (var product : snapshot.products()) {
            UUID id = (UUID) product.get("id");
            var remaining = new ArrayList<>(snapshot.movements().stream()
                    .filter(m -> m.productId().equals(id)).toList());
            BigDecimal balance = BigDecimal.ZERO;
            while (!remaining.isEmpty()) {
                BigDecimal previous = balance;
                var next = remaining.stream()
                        .filter(m -> previous.add(m.signedAmount()).compareTo(m.balanceAfter()) == 0)
                        .findFirst();
                assertThat(next).as("coherent balance_after chain for product %s at %s", id, balance).isPresent();
                balance = next.orElseThrow().balanceAfter();
                assertThat(balance.signum()).isGreaterThanOrEqualTo(0);
                remaining.remove(next.orElseThrow());
            }
            assertThat(balance).isEqualByComparingTo((BigDecimal) product.get("balance"));
        }
        var byOperation = snapshot.movements().stream().filter(m -> "TRANSFER".equals(m.type()))
                .collect(java.util.stream.Collectors.groupingBy(Movement::operationId));
        for (var pair : byOperation.values()) {
            assertThat(pair).hasSize(2);
            assertThat(pair).extracting(Movement::direction).containsExactlyInAnyOrder("DEBIT", "CREDIT");
            assertThat(pair.get(0).amount()).isEqualByComparingTo(pair.get(1).amount());
            assertThat(pair.get(0).productId()).isNotEqualTo(pair.get(1).productId());
        }
    }

    public record ProductRef(UUID id, String cip, String number) { }
    public record Movement(UUID productId, UUID operationId, String type, String direction,
                           BigDecimal amount, BigDecimal balanceAfter) {
        BigDecimal signedAmount() { return "CREDIT".equals(direction) ? amount : amount.negate(); }
    }
    public record Snapshot(List<Map<String, Object>> products, List<Movement> movements,
                           List<Map<String, Object>> executions, List<Map<String, Object>> events) {
        public BigDecimal balance(UUID productId) {
            return products.stream().filter(p -> productId.equals(p.get("id")))
                    .map(p -> (BigDecimal) p.get("balance")).findFirst().orElseThrow();
        }
        public BigDecimal total() {
            return products.stream().map(p -> (BigDecimal) p.get("balance"))
                    .reduce(BigDecimal.ZERO, BigDecimal::add);
        }
        public List<Movement> movements(UUID operationId) {
            return movements.stream().filter(m -> operationId.equals(m.operationId())).toList();
        }
    }
}
