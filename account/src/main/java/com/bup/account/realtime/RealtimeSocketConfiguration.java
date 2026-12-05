package com.bup.account.realtime;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.web.socket.config.annotation.EnableWebSocket;
import org.springframework.web.socket.config.annotation.WebSocketConfigurer;
import tools.jackson.databind.ObjectMapper;

@Configuration
@EnableWebSocket
class RealtimeSocketConfiguration {
    @Bean
    PrivateStompChannel realtimeChannel(JwtDecoder tokens, ObjectMapper json,
            @Value("${REALTIME_AUTH_TIMEOUT_MS:5000}") long authTimeout,
            @Value("${REALTIME_HEARTBEAT_MS:10000}") long heartbeat, JdbcTemplate jdbc) {
        return new PrivateStompChannel(tokens, json, "/user/queue/movements",
                product -> Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS (SELECT 1 FROM products WHERE id=?)", Boolean.class, product)),
                authTimeout, heartbeat);
    }

    @Bean
    WebSocketConfigurer realtimeEndpoint(PrivateStompChannel channel,
            @Value("${REALTIME_ORIGINS:http://localhost:8080,http://127.0.0.1:8080}") String[] origins) {
        if (origins.length == 0 || java.util.Arrays.stream(origins).anyMatch(origin ->
                origin.isBlank() || origin.contains("*"))) throw new IllegalArgumentException("Realtime needs explicit origins");
        return registry -> registry.addHandler(channel, "/ws/account").setAllowedOrigins(origins);
    }

    @Bean(destroyMethod = "shutdown")
    SocketTimer realtimeSocketTimer(PrivateStompChannel channel) {
        var timer = java.util.concurrent.Executors.newSingleThreadScheduledExecutor();
        timer.scheduleWithFixedDelay(channel::tick, 250, 250, java.util.concurrent.TimeUnit.MILLISECONDS);
        return new SocketTimer(timer);
    }
    record SocketTimer(java.util.concurrent.ScheduledExecutorService executor) {
        public void shutdown() { executor.shutdownNow(); }
    }
}
