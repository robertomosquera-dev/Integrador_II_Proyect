package com.bup.account.infrastructure.security;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.authorization.AuthorizationDecision;
import org.springframework.security.authorization.AuthorizationManager;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.converter.RsaKeyConverters;
import org.springframework.security.oauth2.core.*;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.*;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.intercept.AuthorizationFilter;
import org.springframework.security.web.access.intercept.RequestAuthorizationContext;
import org.springframework.security.web.authentication.HttpStatusEntryPoint;
import java.security.interfaces.RSAPublicKey;
import java.time.Duration;
import java.util.*;

@Configuration
@EnableWebSecurity
public class SecurityConfig {
    @Bean JwtDecoder jwtDecoder(@Value("${account.security.public-key}") Resource key,
            @Value("${account.security.issuer}") String issuer, @Value("${account.security.audience}") String audience) throws Exception {
        try (var stream = key.getInputStream()) { return decoder(RsaKeyConverters.x509().convert(stream), issuer, audience); }
    }
    public static JwtDecoder decoder(RSAPublicKey key, String issuer, String audience) {
        var decoder = NimbusJwtDecoder.withPublicKey(key).signatureAlgorithm(SignatureAlgorithm.RS256).build();
        OAuth2TokenValidator<Jwt> claims = jwt -> {
            try {
                String sub = jwt.getSubject();
                if (sub == null || !UUID.fromString(sub).toString().equalsIgnoreCase(sub)
                        || !List.of("user","admin").contains(jwt.getClaim("principal_type"))
                        || !(jwt.getClaims().get("permissions") instanceof List<?> permissions)
                        || permissions.stream().anyMatch(p -> !(p instanceof String))
                        || !(jwt.getClaims().get("names") instanceof String name) || name.isBlank()
                        || jwt.getExpiresAt() == null || jwt.getIssuedAt() == null
                        || !(jwt.getClaims().get("jti") instanceof String jti) || jti.isBlank()
                        || !jwt.getAudience().contains(audience)
                        || (jwt.hasClaim("email") && !(jwt.getClaims().get("email") instanceof String))) {
                    throw new IllegalArgumentException();
                }
                return OAuth2TokenValidatorResult.success();
            } catch (RuntimeException invalid) {
                return OAuth2TokenValidatorResult.failure(new OAuth2Error("invalid_token", "Invalid token claims", null));
            }
        };
        decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(new JwtTimestampValidator(Duration.ZERO),
                new JwtIssuerValidator(issuer), claims));
        return decoder;
    }
    @Bean @Order(1)
    SecurityFilterChain internal(HttpSecurity http, @Value("${account.internal-token:}") String secret) throws Exception {
        return http.securityMatcher("/internal/**").csrf(c -> c.disable())
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .addFilterBefore(new InternalTokenFilter(secret), AuthorizationFilter.class)
                .authorizeHttpRequests(a -> a.anyRequest().authenticated())
                .exceptionHandling(e -> e.authenticationEntryPoint(new HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED)))
                .build();
    }
    @Bean
    SecurityFilterChain api(HttpSecurity http) throws Exception {
        return http.csrf(c -> c.disable()).sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(a -> a
                        .requestMatchers("/docs", "/docs/**", "/scalar/**", "/v3/api-docs/**").permitAll()
                        .requestMatchers(HttpMethod.GET, "/admin/**").access(access("admin","admins.read"))
                        .requestMatchers("/admin/**").access(access("admin","users.status.manage"))
                        .requestMatchers(HttpMethod.PATCH, "/accounts/*/status", "/products/*/status").access(access("user","users.status.update"))
                        .requestMatchers(HttpMethod.GET, "/accounts/**", "/products/**").access(access("user","users.read"))
                        .requestMatchers("/accounts/**", "/products/**", "/transfers").access(access("user","users.update"))
                        .anyRequest().denyAll())
                .oauth2ResourceServer(o -> o.jwt(j -> {})).build();
    }
    private static AuthorizationManager<RequestAuthorizationContext> access(String type, String permission) {
        return (authentication, context) -> {
            Object principal = authentication.get().getPrincipal();
            boolean allowed = principal instanceof Jwt jwt && type.equals(jwt.getClaimAsString("principal_type"))
                    && jwt.<String>getClaimAsStringList("permissions").contains(permission);
            return new AuthorizationDecision(allowed);
        };
    }
}
