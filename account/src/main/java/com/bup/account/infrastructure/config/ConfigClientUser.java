package com.bup.account.infrastructure.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.reactive.function.client.WebClient;

@Configuration
public class ConfigClientUser {

    @Value("${mcc.user:http://localhost:3000}")
    private String userUrl;

    @Bean("webUser")
    public WebClient webClient() {
        return WebClient.builder()
                .baseUrl(userUrl)
                .build();
    }
}
