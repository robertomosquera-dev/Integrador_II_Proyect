package com.bup.account.infrastructure.persistence;

import com.bup.account.config.AccountIntegrationTest;
import com.bup.account.infrastructure.persistence.repository.SpringDataProductRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@AccountIntegrationTest
@Transactional
class AccountStatusMigrationIT {

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private SpringDataProductRepository products;

    /** Characterizes an existing production mismatch; validate does not check nullability. */
    @Test
    void owner_name_migration_is_nullable_although_jpa_declares_it_required() throws Exception {
        assertThat(jdbc.queryForObject("""
                SELECT is_nullable FROM information_schema.columns
                WHERE table_schema = 'public' AND table_name = 'accounts' AND column_name = 'owner_full_name'
                """, String.class)).isEqualTo("YES");
        var column = com.bup.account.infrastructure.persistence.entity.AccountEntity.class
                .getDeclaredField("ownerFullName").getAnnotation(jakarta.persistence.Column.class);
        assertThat(column.nullable()).isFalse();
    }

    @Test
    void flyway_admite_suspended_en_cuenta_y_en_ambas_columnas_del_historial() {
        UUID accountId = UUID.randomUUID();
        jdbc.update("""
                insert into accounts (id, user_id, owner_full_name, status, opened_at, created_at, updated_at)
                values (?, ?, 'Titular', 'SUSPENDED', now(), now(), now())
                """, accountId, UUID.randomUUID());
        jdbc.update("""
                insert into account_status_history
                    (id, account_id, previous_status, new_status, reason, changed_by, changed_at)
                values (?, ?, 'ACTIVE', 'SUSPENDED', 'Revision', ?, now())
                """, UUID.randomUUID(), accountId, UUID.randomUUID());
        jdbc.update("""
                insert into account_status_history
                    (id, account_id, previous_status, new_status, reason, changed_by, changed_at)
                values (?, ?, 'SUSPENDED', 'ACTIVE', 'Revision completa', ?, now())
                """, UUID.randomUUID(), accountId, UUID.randomUUID());

        assertThat(jdbc.queryForObject(
                "select count(*) from account_status_history where account_id = ?", Integer.class, accountId))
                .isEqualTo(2);
    }

    @Test
    void una_cuenta_suspendida_no_admite_abonos_ni_debitos() {
        UUID accountId = UUID.randomUUID();
        UUID productId = UUID.randomUUID();
        jdbc.update("""
                insert into accounts (id, user_id, owner_full_name, status, opened_at, created_at, updated_at)
                values (?, ?, 'Titular', 'SUSPENDED', now(), now(), now())
                """, accountId, UUID.randomUUID());
        jdbc.update("""
                insert into products (id, account_id, type, alias, balance, currency, status,
                                      cip, card_number, opened_at, created_at, updated_at)
                values (?, ?, 'SAVINGS', 'Ahorros', 100, 'PEN', 'ACTIVE',
                        '12345678901234567890', '1234567890123456', now(), now(), now())
                """, productId, accountId);

        assertThat(products.credit(productId, BigDecimal.TEN)).isZero();
        assertThat(products.debit(productId, BigDecimal.TEN)).isZero();
        assertThat(jdbc.queryForObject("select balance from products where id = ?",
                BigDecimal.class, productId)).isEqualByComparingTo("100");
    }
}
