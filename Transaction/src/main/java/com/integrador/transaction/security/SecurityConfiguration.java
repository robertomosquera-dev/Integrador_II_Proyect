package com.integrador.transaction.security;

import org.springframework.context.annotation.*;
import org.springframework.http.HttpMethod;
import org.springframework.security.authorization.*;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.intercept.RequestAuthorizationContext;

@Configuration
public class SecurityConfiguration {
    @Bean
    SecurityFilterChain api(HttpSecurity http) throws Exception {
        return http.csrf(csrf -> csrf.disable())
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(
                        a ->
                                a.dispatcherTypeMatchers(jakarta.servlet.DispatcherType.ERROR)
                                        .permitAll()
                                        .requestMatchers(HttpMethod.GET, "/v3/api-docs")
                                        .permitAll()
                                        .requestMatchers(HttpMethod.GET, "/transfers/*", "/transfers/recipients/recent")
                                        .access(user("users.read"))
                                        .requestMatchers(
                                                HttpMethod.POST, "/transfers", "/transfers/*/retry")
                                        .access(user("users.update"))
                                        .anyRequest()
                                        .denyAll())
                .oauth2ResourceServer(r -> r.jwt(Customizer.withDefaults()))
                .build();
    }

    private AuthorizationManager<RequestAuthorizationContext> user(String permission) {
        return (auth, ctx) ->
                new AuthorizationDecision(
                        auth.get().getPrincipal() instanceof Jwt jwt
                                && "user".equals(jwt.getClaimAsString("principal_type"))
                                && jwt.getClaimAsStringList("permissions").contains(permission));
    }
}
