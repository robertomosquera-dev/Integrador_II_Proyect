package com.bup.notification.config;

import org.springframework.jdbc.core.JdbcTemplate;

public final class DatabaseCleanup {
    private DatabaseCleanup() {}

    public static void clear(JdbcTemplate jdbc) {
        jdbc.execute("TRUNCATE notification_delivery");
    }
}
