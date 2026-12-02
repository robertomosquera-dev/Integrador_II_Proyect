package com.bup.account.config;

import com.bup.account.support.database.DatabaseCleaner;
import org.springframework.beans.factory.config.BeanFactoryPostProcessor;
import org.springframework.beans.factory.support.BeanDefinitionRegistry;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.scheduling.config.TaskManagementConfigUtils;
import org.testcontainers.containers.PostgreSQLContainer;

import javax.sql.DataSource;

@TestConfiguration(proxyBeanMethods = false)
public class PostgreSqlTestConfiguration {
    @Bean
    @ServiceConnection
    PostgreSQLContainer<?> postgres() {
        return newPostgresContainer();
    }

    /** Shared PostgreSQL image and defaults for service-level and cross-process test runs. */
    public static PostgreSQLContainer<?> newPostgresContainer() {
        return new PostgreSQLContainer<>("postgres:16-alpine").withDatabaseName("account_service");
    }

    @Bean
    DatabaseCleaner databaseCleaner(DataSource dataSource, PostgreSQLContainer<?> postgres) {
        return new DatabaseCleaner(dataSource, postgres);
    }

    /** Keep the real scheduler/dispatcher beans, but invoke their work explicitly in tests. */
    @Bean
    static BeanFactoryPostProcessor disableAutomaticScheduling() {
        return beanFactory -> {
            var registry = (BeanDefinitionRegistry) beanFactory;
            String processor = TaskManagementConfigUtils.SCHEDULED_ANNOTATION_PROCESSOR_BEAN_NAME;
            if (registry.containsBeanDefinition(processor)) {
                registry.removeBeanDefinition(processor);
            }
        };
    }
}
