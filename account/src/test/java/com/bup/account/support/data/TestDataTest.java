package com.bup.account.support.data;

import com.bup.account.domain.model.AccountStatus;
import com.bup.account.domain.model.ProductStatus;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class TestDataTest {
    @Test
    void accounts_and_nested_products_do_not_share_mutable_state() {
        var first = ProductTestData.activeProduct().build();
        var second = ProductTestData.activeProduct().build();
        first.getAccount().changeStatus(AccountStatus.INACTIVE);
        first.changeAlias("Alias cambiado");
        first.changeStatus(ProductStatus.INACTIVE);

        assertThat(second).isNotSameAs(first);
        assertThat(second.getAccount()).isNotSameAs(first.getAccount());
        assertThat(second.getAccount().getStatus()).isEqualTo(AccountStatus.ACTIVE);
        assertThat(second.getAlias()).isEqualTo("Mis ahorros");
        assertThat(second.getStatus()).isEqualTo(ProductStatus.ACTIVE);
        assertThat(AccountTestData.activeAccount().build()).isNotSameAs(AccountTestData.activeAccount().build());
    }

    @Test
    void transfer_requests_are_fresh_and_deterministic() {
        var first = TransferTestData.request("30.0000");
        var second = TransferTestData.request("30.0000");
        assertThat(first).isEqualTo(second).isNotSameAs(second);
        assertThat(first.amount()).isEqualByComparingTo("30.0000");
    }
}
