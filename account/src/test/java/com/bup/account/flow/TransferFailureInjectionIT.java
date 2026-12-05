package com.bup.account.flow;

import com.bup.account.application.service.AccountService;
import com.bup.account.application.service.TransferService;
import com.bup.account.config.AccountIntegrationTest;
import com.bup.account.infrastructure.event.JdbcAccountEventOutbox;
import com.bup.account.infrastructure.persistence.adapter.JdbcTransferExecutionAdapter;
import com.bup.account.infrastructure.persistence.adapter.JpaProductMovementRepositoryAdapter;
import com.bup.account.infrastructure.persistence.adapter.JpaProductRepositoryAdapter;
import com.bup.account.support.database.DatabaseCleaner;
import com.bup.account.support.transfer.TransferLedgerFixture;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.concurrent.atomic.AtomicBoolean;

import static com.bup.account.support.transfer.TransferLedgerFixture.OWNER;
import static com.bup.account.support.transfer.TransferLedgerFixture.asUser;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.reset;

/** The spies execute real writes before a deliberate failure, including the real outbox. */
@AccountIntegrationTest
class TransferFailureInjectionIT {
    @Autowired AccountService accounts;
    @Autowired TransferService transfers;
    @Autowired JdbcTemplate jdbc;
    @Autowired PlatformTransactionManager transactions;
    @Autowired DatabaseCleaner cleaner;
    @MockitoSpyBean JpaProductRepositoryAdapter products;
    @MockitoSpyBean JpaProductMovementRepositoryAdapter movements;
    @MockitoSpyBean JdbcTransferExecutionAdapter executions;
    @MockitoSpyBean JdbcAccountEventOutbox outbox;
    private TransferLedgerFixture ledger;

    enum Stage { AFTER_DEBIT, AFTER_FIRST_MOVEMENT, AFTER_RESULT, AFTER_OUTBOX }

    @BeforeEach
    void setup() {
        cleaner.clean();
        ledger = new TransferLedgerFixture(jdbc, transactions, accounts, transfers);
        ledger.openAndFund();
    }

    @ParameterizedTest
    @EnumSource(Stage.class)
    void late_failure_rolls_back_every_write_and_same_key_can_retry(Stage stage) {
        var before = ledger.snapshot();
        var reached = failAfter(stage);

        assertThatThrownBy(() -> asUser(OWNER,
                () -> transfers.transfer("retry-after-rollback", ledger.request("30.0000"))))
                .isInstanceOf(ControlledFailure.class).hasMessage("controlled failure " + stage);
        assertThat(reached).isTrue();
        assertThat(ledger.snapshot()).isEqualTo(before);

        reset(products, movements, executions, outbox);
        var response = asUser(OWNER,
                () -> transfers.transfer("retry-after-rollback", ledger.request("30.0000")));
        var after = ledger.snapshot();
        assertThat(after.balance(ledger.source().id())).isEqualByComparingTo("70");
        assertThat(after.balance(ledger.destination().id())).isEqualByComparingTo("50");
        assertThat(after.total()).isEqualByComparingTo(before.total());
        assertThat(after.movements(response.operationId())).hasSize(2);
        assertThat(after.executions()).hasSize(1);
        assertThat(after.events()).hasSize(before.events().size() + 3);
        ledger.assertLedger(after);
    }

    @Test
    void compatibility_entry_rolls_back_even_after_outbox_insert() {
        var before = ledger.snapshot();
        var reached = failAfter(Stage.AFTER_OUTBOX);
        assertThatThrownBy(() -> asUser(OWNER, () -> transfers.transfer(ledger.request("30.0000"))))
                .isInstanceOf(ControlledFailure.class).hasMessage("controlled failure AFTER_OUTBOX");
        assertThat(reached).isTrue();
        assertThat(ledger.snapshot()).isEqualTo(before);
    }

    private AtomicBoolean failAfter(Stage stage) {
        var reached = new AtomicBoolean();
        switch (stage) {
            case AFTER_DEBIT -> doAnswer(call -> {
                Object result = call.callRealMethod();
                assertThat(result).isEqualTo(1);
                assertThat(jdbc.queryForObject("SELECT balance FROM products WHERE id = ?",
                        java.math.BigDecimal.class, ledger.source().id())).isEqualByComparingTo("70");
                throw failure(stage, reached);
            }).when(products).debit(any(), any());
            case AFTER_FIRST_MOVEMENT -> doAnswer(call -> {
                call.callRealMethod();
                assertThat(jdbc.queryForObject("SELECT count(*) FROM account_movements WHERE operation_type = 'TRANSFER'",
                        Long.class)).isEqualTo(1);
                assertThat(jdbc.queryForObject("""
                        SELECT count(*) FROM account_event_outbox
                        WHERE event_type = 'PRODUCT_MOVEMENT_CREATED' AND published_at IS NULL
                          AND payload->>'operationType' = 'TRANSFER'
                        """, Long.class)).isEqualTo(1);
                throw failure(stage, reached);
            }).when(movements).create(any());
            case AFTER_RESULT -> doAnswer(call -> {
                call.callRealMethod();
                assertThat(jdbc.queryForObject("SELECT count(*) FROM transfer_execution WHERE operation_id IS NOT NULL",
                        Long.class)).isEqualTo(1);
                throw failure(stage, reached);
            }).when(executions).complete(anyString(), any());
            case AFTER_OUTBOX -> doAnswer(call -> {
                call.callRealMethod();
                assertThat(jdbc.queryForObject("SELECT count(*) FROM account_event_outbox WHERE event_type = 'TRANSFER_COMPLETED'",
                        Long.class)).isEqualTo(1);
                throw failure(stage, reached);
            }).when(outbox).append(any(), anyString(), anyString(), eq("TRANSFER_COMPLETED"), anyInt(), any(), any(), any());
        }
        return reached;
    }

    private ControlledFailure failure(Stage stage, AtomicBoolean reached) {
        assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isTrue();
        reached.set(true);
        return new ControlledFailure("controlled failure " + stage);
    }

    /** Avoid Spring's translation of IllegalStateException at a @Repository boundary. */
    private static final class ControlledFailure extends RuntimeException {
        ControlledFailure(String message) { super(message); }
    }
}
