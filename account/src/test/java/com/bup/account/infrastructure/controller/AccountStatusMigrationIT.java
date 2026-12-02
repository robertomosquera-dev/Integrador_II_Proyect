package com.bup.account.infrastructure.controller;

import com.bup.account.application.port.out.AccountEventPublisherPort;
import com.bup.account.application.port.out.TransferEventPublisherPort;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.core.KafkaAdmin;
import org.springframework.transaction.annotation.Transactional;
import com.bup.account.infrastructure.persistence.repository.SpringDataProductRepository;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.util.UUID;
import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@Testcontainers
class AccountStatusMigrationIT {

    @Container
    @ServiceConnection
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine");

    @MockitoBean
    private AccountEventPublisherPort accountEventPublisherPort;

    @MockitoBean
    private TransferEventPublisherPort transferEventPublisherPort;

    @MockitoBean
    private KafkaAdmin kafkaAdmin;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private SpringDataProductRepository products;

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
    @Transactional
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
