package com.bup.account.domain.model;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DisplayName("AccountStatus: maquina de estados")
class AccountStatusTest {

    @ParameterizedTest(name = "{0} -> {1} es valida")
    @CsvSource({
            "ACTIVE,   INACTIVE",
            "ACTIVE,   SUSPENDED",
            "ACTIVE,   CLOSED",
            "INACTIVE, ACTIVE",
            "INACTIVE, SUSPENDED",
            "SUSPENDED, ACTIVE",
            "SUSPENDED, INACTIVE",
            "INACTIVE, CLOSED"
    })
    void transiciones_validas(AccountStatus from, AccountStatus to) {
        assertThat(from.canTransitionTo(to)).isTrue();
        assertThatCode(() -> from.validateTransitionTo(to)).doesNotThrowAnyException();
    }

    @ParameterizedTest(name = "{0} -> {1} se rechaza")
    @CsvSource({
            "CLOSED,   ACTIVE",
            "CLOSED,   INACTIVE",
            "CLOSED,   SUSPENDED",
            "CLOSED,   CLOSED",
            "ACTIVE,   ACTIVE",
            "INACTIVE, INACTIVE",
            "SUSPENDED, SUSPENDED",
            "SUSPENDED, CLOSED"
    })
    void transiciones_invalidas(AccountStatus from, AccountStatus to) {
        assertThat(from.canTransitionTo(to)).isFalse();
        assertThatThrownBy(() -> from.validateTransitionTo(to))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("Invalid account status transition: " + from + " -> " + to);
    }

    @Test
    void cada_estado_declara_sus_destinos() {
        assertThat(AccountStatus.ACTIVE.allowedTransitions())
                .containsExactlyInAnyOrder(AccountStatus.INACTIVE, AccountStatus.SUSPENDED, AccountStatus.CLOSED);
        assertThat(AccountStatus.INACTIVE.allowedTransitions())
                .containsExactlyInAnyOrder(AccountStatus.ACTIVE, AccountStatus.SUSPENDED, AccountStatus.CLOSED);
        assertThat(AccountStatus.SUSPENDED.allowedTransitions())
                .containsExactlyInAnyOrder(AccountStatus.ACTIVE, AccountStatus.INACTIVE);
        assertThat(AccountStatus.CLOSED.allowedTransitions()).isEmpty();
    }

    @Test
    void ningun_estado_puede_transicionar_a_si_mismo() {
        for (AccountStatus status : AccountStatus.values()) {
            assertThat(status.allowedTransitions()).doesNotContain(status);
        }
    }

    @Test
    void rechaza_un_estado_destino_nulo() {
        assertThat(AccountStatus.ACTIVE.canTransitionTo(null)).isFalse();
    }

    @Test
    void cerrar_deja_constancia_de_la_fecha_en_la_cuenta() {
        Account account = Account.builder().userId(java.util.UUID.randomUUID()).build();
        account.open();

        account.changeStatus(AccountStatus.CLOSED);

        assertThat(account.getStatus()).isEqualTo(AccountStatus.CLOSED);
        assertThat(account.getClosedAt()).isNotNull();
    }
}
