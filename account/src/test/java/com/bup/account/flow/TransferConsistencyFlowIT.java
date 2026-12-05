package com.bup.account.flow;

import com.bup.account.application.dto.TransferRequest;
import com.bup.account.application.service.AccountService;
import com.bup.account.application.service.TransferService;
import com.bup.account.config.AccountIntegrationTest;
import com.bup.account.support.database.DatabaseCleaner;
import com.bup.account.support.transfer.TransferLedgerFixture;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;

import static com.bup.account.support.transfer.TransferLedgerFixture.OTHER;
import static com.bup.account.support.transfer.TransferLedgerFixture.OWNER;
import static com.bup.account.support.transfer.TransferLedgerFixture.asUser;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@AccountIntegrationTest
class TransferConsistencyFlowIT {
    @Autowired AccountService accounts;
    @Autowired TransferService transfers;
    @Autowired JdbcTemplate jdbc;
    @Autowired PlatformTransactionManager transactions;
    @Autowired DatabaseCleaner cleaner;
    private TransferLedgerFixture ledger;

    @BeforeEach
    void setup() {
        cleaner.clean();
        ledger = new TransferLedgerFixture(jdbc, transactions, accounts, transfers);
        ledger.openAndFund();
    }

    @Test
    void compatibility_entry_commits_balances_movements_result_and_outbox_together() {
        var before = ledger.snapshot();
        var response = asUser(OWNER, () -> transfers.transfer(ledger.request("30.0000")));
        var after = ledger.snapshot();

        assertThat(after.balance(ledger.source().id())).isEqualByComparingTo("70.0000");
        assertThat(after.balance(ledger.destination().id())).isEqualByComparingTo("50.0000");
        assertThat(after.total()).isEqualByComparingTo(before.total());
        assertThat(after.movements(response.operationId())).hasSize(2);
        assertThat(after.movements()).hasSize(before.movements().size() + 2);
        assertThat(after.executions()).hasSize(1);
        assertThat(after.executions().getFirst().get("operation_id")).isEqualTo(response.operationId());
        assertThat(after.events()).hasSize(before.events().size() + 3);
        ledger.assertLedger(after);
    }

    @Test
    void numerically_equal_amount_replays_without_new_ledger_or_outbox_writes() {
        var first = asUser(OWNER, () -> transfers.transfer("same-operation", ledger.request("10.0")));
        var committed = ledger.snapshot();
        var replay = asUser(OWNER, () -> transfers.transfer("same-operation", ledger.request("10.00")));

        assertThat(replay).isEqualTo(first);
        assertThat(ledger.snapshot()).isEqualTo(committed);
        ledger.assertLedger(committed);
    }

    @ParameterizedTest
    @ValueSource(strings = {"source", "destinationCip", "destinationNumber", "amount", "user"})
    void reused_key_with_different_data_or_user_has_no_financial_effect(String change) {
        var original = ledger.request("10.00");
        asUser(OWNER, () -> transfers.transfer("owned-operation", original));
        var committed = ledger.snapshot();
        TransferRequest changed = switch (change) {
            case "source" -> new TransferRequest(ledger.destination().number(), original.destinationCip(),
                    original.destinationAccountNumber(), original.amount(), original.description());
            case "destinationCip" -> new TransferRequest(original.productAccountNumber(), ledger.source().cip(),
                    original.destinationAccountNumber(), original.amount(), original.description());
            case "destinationNumber" -> new TransferRequest(original.productAccountNumber(), original.destinationCip(),
                    ledger.source().number(), original.amount(), original.description());
            case "amount" -> ledger.request("11.00");
            default -> original;
        };

        assertThatThrownBy(() -> asUser("user".equals(change) ? OTHER : OWNER,
                () -> transfers.transfer("owned-operation", changed)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("Idempotency key was used with different transfer data");
        assertThat(ledger.snapshot()).isEqualTo(committed);
    }

    @Test
    void destination_numeric_overflow_rolls_back_the_already_executed_debit() {
        transfers.creditProduct(ledger.destination().id(),
                com.bup.account.support.data.TransferTestData.creditRequest("999999999999979.9999"));
        var before = ledger.snapshot();

        assertThatThrownBy(() -> asUser(OWNER,
                () -> transfers.transfer("overflow", ledger.request("0.0001"))))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThat(ledger.snapshot()).isEqualTo(before);
        ledger.assertLedger(before);
    }

    @ParameterizedTest
    @ValueSource(strings = {"0.00001", "10.00001", "1000000000000000"})
    void invalid_precision_cannot_round_balances_or_poison_idempotency(String amount) {
        var before = ledger.snapshot();
        assertThatThrownBy(() -> asUser(OWNER,
                () -> transfers.transfer("invalid-precision", ledger.request(amount))))
                .isInstanceOf(com.bup.account.application.exception.TransferRejectionException.class)
                .satisfies(error -> assertThat(
                        ((com.bup.account.application.exception.TransferRejectionException) error).code())
                        .isEqualTo("INVALID_AMOUNT"));
        assertThat(ledger.snapshot()).isEqualTo(before);
    }
}
