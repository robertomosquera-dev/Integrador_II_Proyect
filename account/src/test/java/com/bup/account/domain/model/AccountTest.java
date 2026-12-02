package com.bup.account.domain.model;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DisplayName("Account (relacion bancaria general del usuario)")
class AccountTest {

    private static Account newAccount() {
        return Account.builder()
                .userId(UUID.randomUUID())
                .build();
    }

    @Test
    void open_deja_la_cuenta_activa() {
        Account account = newAccount();

        account.open();

        assertThat(account.getStatus()).isEqualTo(AccountStatus.ACTIVE);
    }

    @Test
    void aplica_el_valor_por_defecto_del_builder() {
        assertThat(newAccount().getOpenedAt()).isNotNull();
    }

    @Test
    void rechaza_reabrir_una_cuenta_ya_abierta() {
        Account account = newAccount();
        account.open();

        assertThatThrownBy(account::open)
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("Account already opened");
    }
}
