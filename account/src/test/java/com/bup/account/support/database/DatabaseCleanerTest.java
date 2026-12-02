package com.bup.account.support.database;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.testcontainers.containers.PostgreSQLContainer;

import java.sql.Connection;
import java.sql.DatabaseMetaData;
import javax.sql.DataSource;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Mocking the container here must not start Docker during the unit-test phase. */
@ExtendWith(MockitoExtension.class)
class DatabaseCleanerTest {
    @Mock DataSource dataSource;
    @Mock Connection connection;
    @Mock DatabaseMetaData metadata;
    @Mock PostgreSQLContainer<?> postgres;

    private DatabaseCleaner cleaner;

    @BeforeEach
    void setup() throws Exception {
        cleaner = new DatabaseCleaner(dataSource, postgres);
        when(dataSource.getConnection()).thenReturn(connection);
        when(connection.getMetaData()).thenReturn(metadata);
        when(postgres.getJdbcUrl()).thenReturn("jdbc:postgresql://localhost:65432/test");
    }

    @Test
    void refuses_any_database_other_than_the_container() throws Exception {
        when(metadata.getURL()).thenReturn("jdbc:postgresql://localhost:5432/development");
        when(postgres.isRunning()).thenReturn(true);
        assertThatThrownBy(cleaner::clean).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("outside the test container");
        verify(connection, never()).createStatement();
        verify(connection).close();
    }

    @Test
    void refuses_a_stopped_container() throws Exception {
        when(metadata.getURL()).thenReturn("jdbc:postgresql://localhost:65432/test");
        when(postgres.isRunning()).thenReturn(false);
        assertThatThrownBy(cleaner::clean).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("outside the test container");
        verify(connection, never()).createStatement();
    }
}
