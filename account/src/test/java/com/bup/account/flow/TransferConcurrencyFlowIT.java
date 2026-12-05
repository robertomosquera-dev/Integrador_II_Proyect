package com.bup.account.flow;

import com.bup.account.application.dto.TransferRequest;
import com.bup.account.application.dto.TransferResponse;
import com.bup.account.application.exception.TransferRejectionException;
import com.bup.account.application.service.AccountService;
import com.bup.account.application.service.TransferService;
import com.bup.account.config.AccountIntegrationTest;
import com.bup.account.infrastructure.persistence.adapter.JdbcTransferExecutionAdapter;
import com.bup.account.support.database.DatabaseCleaner;
import com.bup.account.support.transfer.TransferLedgerFixture;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static com.bup.account.support.transfer.TransferLedgerFixture.OTHER;
import static com.bup.account.support.transfer.TransferLedgerFixture.OWNER;
import static com.bup.account.support.transfer.TransferLedgerFixture.asUser;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;

@AccountIntegrationTest
class TransferConcurrencyFlowIT {
    @Autowired AccountService accounts;
    @Autowired TransferService transfers;
    @Autowired JdbcTemplate jdbc;
    @Autowired PlatformTransactionManager transactions;
    @Autowired DatabaseCleaner cleaner;
    @MockitoSpyBean JdbcTransferExecutionAdapter executions;
    private TransferLedgerFixture ledger;

    @BeforeEach
    void setup() {
        cleaner.clean();
        ledger = new TransferLedgerFixture(jdbc, transactions, accounts, transfers);
        ledger.openAndFund();
    }

    @Test
    void competing_transfers_cannot_spend_the_same_funds_twice() throws Exception {
        var results = together(() -> transfer(OWNER, "competing-1", ledger.request("80.00")),
                () -> transfer(OWNER, "competing-2", ledger.request("80.00")));
        assertThat(results.stream().filter(r -> r.response() != null)).hasSize(1);
        assertThat(results.stream().map(Outcome::rejection).filter(java.util.Objects::nonNull))
                .containsExactly("INSUFFICIENT_FUNDS");
        var after = assertCommittedOperations(1);
        assertThat(after.balance(ledger.source().id())).isEqualByComparingTo("20");
        assertThat(after.balance(ledger.destination().id())).isEqualByComparingTo("100");
    }

    @Test
    void simultaneous_same_key_returns_one_operation_and_one_event() throws Exception {
        var results = together(() -> transfer(OWNER, "same-key", ledger.request("30.0")),
                () -> transfer(OWNER, "same-key", ledger.request("30.00")));
        assertThat(results).extracting(Outcome::rejection).containsOnlyNulls();
        assertThat(results.get(0).response()).isEqualTo(results.get(1).response());
        var after = assertCommittedOperations(1);
        assertThat(after.balance(ledger.source().id())).isEqualByComparingTo("70");
        assertThat(after.balance(ledger.destination().id())).isEqualByComparingTo("50");
    }

    @Test
    void opposite_transfers_finish_with_consistent_balances_and_ledger() throws Exception {
        var results = together(() -> transfer(OWNER, "forward", ledger.request("30.00")),
                () -> transfer(OTHER, "reverse", ledger.reverseRequest("10.00")));
        assertThat(results).extracting(Outcome::rejection).containsOnlyNulls();
        assertThat(results.get(0).response().operationId()).isNotEqualTo(results.get(1).response().operationId());
        var after = assertCommittedOperations(2);
        assertThat(after.balance(ledger.source().id())).isEqualByComparingTo("80");
        assertThat(after.balance(ledger.destination().id())).isEqualByComparingTo("40");
    }

    private TransferLedgerFixture.Snapshot assertCommittedOperations(int count) {
        var after = ledger.snapshot();
        assertThat(after.total()).isEqualByComparingTo("120.0000");
        assertThat(after.movements()).hasSize(2 + 2 * count); // Both funding entries remain.
        assertThat(after.executions()).hasSize(count);
        assertThat(after.events()).hasSize(4 + 3 * count);
        assertThat(after.events().stream().filter(e -> "TRANSFER_COMPLETED".equals(e.get("event_type"))))
                .hasSize(count);
        ledger.assertLedger(after);
        return after;
    }

    private Outcome transfer(UUID user, String key, TransferRequest request) {
        try {
            return new Outcome(asUser(user, () -> transfers.transfer(key, request)), null);
        } catch (TransferRejectionException failure) {
            return new Outcome(null, failure.code());
        }
    }

    private List<Outcome> together(Callable<Outcome> first, Callable<Outcome> second) throws Exception {
        var ready = new CyclicBarrier(2);
        var connections = ConcurrentHashMap.<Integer>newKeySet();
        // Both real service transactions own different PostgreSQL connections before writing.
        // The spy observes/co-ordinates only; the adapter still executes every real SQL statement.
        doAnswer(call -> {
            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isTrue();
            connections.add(jdbc.queryForObject("SELECT pg_backend_pid()", Integer.class));
            ready.await(5, TimeUnit.SECONDS);
            return call.callRealMethod();
        }).when(executions).reserveOrFind(anyString(), any(), any());

        var pool = Executors.newFixedThreadPool(2);
        var left = pool.submit(first);
        var right = pool.submit(second);
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(15);
        try {
            var results = List.of(left.get(Math.max(1, deadline - System.nanoTime()), TimeUnit.NANOSECONDS),
                    right.get(Math.max(1, deadline - System.nanoTime()), TimeUnit.NANOSECONDS));
            assertThat(connections).hasSize(2);
            return results;
        } finally {
            left.cancel(true);
            right.cancel(true);
            pool.shutdownNow();
            assertThat(pool.awaitTermination(5, TimeUnit.SECONDS)).as("workers stopped before cleanup").isTrue();
        }
    }

    private record Outcome(TransferResponse response, String rejection) { }
}
