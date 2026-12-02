package com.bup.account.support.security;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.beans.factory.config.BeanFactoryPostProcessor;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MapPropertySource;
import java.util.Map;

@TestConfiguration(proxyBeanMethods = false)
public class TestSecurityConfiguration {
    @Bean static BeanFactoryPostProcessor testSecurityProperties(ConfigurableEnvironment env) {
        return factory -> env.getPropertySources().addFirst(new MapPropertySource("testJwt", Map.of(
                "account.security.public-key", TestAuth.PUBLIC_KEY,
                "account.security.issuer", TestAuth.ISSUER,
                "account.security.audience", TestAuth.AUDIENCE,
                "account.internal-token", TestAuth.INTERNAL_TOKEN)));
    }
}
