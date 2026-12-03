package com.integrador.transaction.config;

import org.springframework.jdbc.core.JdbcTemplate;

/** Clears only application data; Flyway history remains intact. */
public final class DatabaseCleanup {
    private DatabaseCleanup() {}

    public static void clear(JdbcTemplate database) {
        database.execute("TRUNCATE transfer_request, outbox_event, processed_event");
    }
}
