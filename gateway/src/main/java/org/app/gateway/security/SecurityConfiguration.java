package org.app.gateway.security;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.HttpStatusEntryPoint;

@Configuration
@EnableWebSecurity
public class SecurityConfiguration {

    @Bean
    SecurityFilterChain gatewaySecurity(HttpSecurity http) throws Exception {
        return http
                .csrf(csrf -> csrf.disable())
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(requests -> requests
                        .requestMatchers(request -> "GET".equals(request.getMethod())
                                && java.util.Set.of("/ws/account", "/ws/notifications").contains(request.getRequestURI())
                                && "websocket".equalsIgnoreCase(request.getHeader("Upgrade"))).permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/notification/notifications/me").authenticated()
                        .requestMatchers(HttpMethod.PATCH, "/api/notification/notifications/*/read").authenticated()
                        .requestMatchers("/internal/**", "/api/notification/**", "/openapi/notification", "/api/user/internal/**", "/api/account/internal/**", "/api/transaction/internal/**")
                        .denyAll()
                        .requestMatchers(HttpMethod.POST, "/api/account/transfers", "/api/account/transfers/")
                        .denyAll()
                        .requestMatchers(HttpMethod.GET, "/docs", "/admin", "/admin/**").permitAll()
                        .requestMatchers("/openapi/user", "/openapi/account", "/openapi/transaction", "/swagger-ui/**", "/swagger-ui.html",
                                "/v3/api-docs/swagger-config", "/webjars/**")
                        .permitAll()
                        .requestMatchers(HttpMethod.POST,
                                "/api/user/auth/register/user",
                                "/api/user/auth/login/credentials/user",
                                "/api/user/auth/login/credentials/admin",
                                "/api/user/auth/login/face",
                                "/api/user/auth/device-change/request",
                                "/api/user/auth/device-change/confirm")
                        .permitAll()
                        .requestMatchers(HttpMethod.PATCH, "/api/user/auth/users/*/verify")
                        .permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/user/auth/users/*/activation-code")
                        .permitAll()
                        .anyRequest().authenticated())
                .exceptionHandling(errors -> errors
                        .authenticationEntryPoint(new HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED))
                        .accessDeniedHandler((request, response, exception) ->
                                response.setStatus(HttpStatus.FORBIDDEN.value())))
                .oauth2ResourceServer(resourceServer -> resourceServer.jwt(Customizer.withDefaults()))
                .build();
    }
}
