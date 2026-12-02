package com.bup.account.flow;

import com.bup.account.config.AccountIntegrationTest;
import com.bup.account.support.database.DatabaseCleaner;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.config.TaskManagementConfigUtils;

import static org.assertj.core.api.Assertions.assertThat;

@AccountIntegrationTest
class AccountApplicationIT {
    @Autowired DatabaseCleaner databaseCleaner;
    @Autowired ApplicationContext context;
    @Autowired JdbcTemplate jdbc;

    @Test
    void contextLoads() {
        databaseCleaner.clean();
        assertThat(context.containsBean(TaskManagementConfigUtils.SCHEDULED_ANNOTATION_PROCESSOR_BEAN_NAME)).isFalse();
        assertThat(context.getBean(com.bup.account.infrastructure.event.AccountOutboxScheduler.class)).isNotNull();
    }

    @Test
    void cleanup_removes_committed_data_and_preserves_migrations() {
        databaseCleaner.clean();
        long migrations = jdbc.queryForObject(
                "SELECT count(*) FROM flyway_schema_history WHERE success", Long.class);
        assertThat(migrations).isEqualTo(6);
        jdbc.update("""
                INSERT INTO accounts (id, user_id, owner_full_name, status, opened_at, created_at, updated_at)
                VALUES (?, ?, 'Titular Prueba', 'ACTIVE', now(), now(), now())
                """, com.bup.account.support.data.AccountTestData.ACCOUNT_ID,
                com.bup.account.support.data.AccountTestData.USER_ID);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM accounts", Long.class)).isEqualTo(1);

        databaseCleaner.clean();

        assertThat(jdbc.queryForObject("SELECT count(*) FROM accounts", Long.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM flyway_schema_history WHERE success", Long.class))
                .isEqualTo(migrations);
    }
}
