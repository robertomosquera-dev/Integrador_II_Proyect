package com.bup.account.support.database;

import org.testcontainers.containers.PostgreSQLContainer;

import java.sql.SQLException;
import javax.sql.DataSource;

/** Cleans committed flow data only after verifying the connection belongs to our container. */
public final class DatabaseCleaner {
    private final DataSource dataSource;
    private final PostgreSQLContainer<?> postgres;

    public DatabaseCleaner(DataSource dataSource, PostgreSQLContainer<?> postgres) {
        this.dataSource = dataSource;
        this.postgres = postgres;
    }

    public void clean() {
        try (var connection = dataSource.getConnection()) {
            String actual = connection.getMetaData().getURL().split("\\?", 2)[0];
            String expected = postgres.getJdbcUrl().split("\\?", 2)[0];
            if (!postgres.isRunning() || !actual.equals(expected)) {
                throw new IllegalStateException("Refusing to clean a database outside the test container");
            }
            try (var statement = connection.createStatement()) {
                statement.execute("""
                        TRUNCATE TABLE account_event_outbox, transfer_execution, account_movements,
                            account_status_history, products, accounts
                        """);
            }
        } catch (SQLException failure) {
            throw new IllegalStateException("Could not clean the PostgreSQL test database", failure);
        }
    }
}
