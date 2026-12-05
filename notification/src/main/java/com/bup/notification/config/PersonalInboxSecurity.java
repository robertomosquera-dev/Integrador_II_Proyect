package com.bup.notification.config;

import java.time.Duration;
import java.util.List;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.authorization.AuthorizationDecision;
import org.springframework.security.authorization.AuthorizationManager;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.converter.RsaKeyConverters;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.*;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.HttpStatusEntryPoint;
import org.springframework.security.web.access.intercept.RequestAuthorizationContext;
import static org.springframework.security.config.Customizer.withDefaults;

@Configuration
public class PersonalInboxSecurity {
    @Bean
    JwtDecoder jwtDecoder(
            @Value("${notification.security.public-key}") Resource key,
            @Value("${notification.security.issuer}") String issuer,
            @Value("${notification.security.audience}") String audience) throws java.io.IOException {
        NimbusJwtDecoder decoder;
        try (var stream = key.getInputStream()) {
            decoder = NimbusJwtDecoder.withPublicKey(RsaKeyConverters.x509().convert(stream))
                    .signatureAlgorithm(SignatureAlgorithm.RS256).build();
        }
        decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(
                new JwtTimestampValidator(Duration.ZERO), new JwtIssuerValidator(issuer),
                jwt -> claims(jwt, audience)));
        return decoder;
    }

    private OAuth2TokenValidatorResult claims(Jwt jwt, String audience) {
        try {
            String sub = jwt.getSubject();
            if (sub != null && UUID.fromString(sub).toString().equalsIgnoreCase(sub)
                    && List.of("user", "admin").contains(jwt.getClaim("principal_type"))
                    && jwt.getClaims().get("permissions") instanceof List<?> permissions
                    && permissions.stream().allMatch(String.class::isInstance)
                    && jwt.getExpiresAt() != null && jwt.getIssuedAt() != null
                    && jwt.getAudience().contains(audience)
                    && jwt.getClaims().get("names") instanceof String name && !name.isBlank()
                    && jwt.getClaims().get("jti") instanceof String jti && !jti.isBlank()) {
                return OAuth2TokenValidatorResult.success();
            }
        } catch (RuntimeException invalidClaims) {
            // Reject malformed claims using the same public error as a failed signature.
        }
        return OAuth2TokenValidatorResult.failure(new OAuth2Error("invalid_token"));
    }

    @Bean
    SecurityFilterChain personalInboxChain(HttpSecurity http) throws Exception {
        return http.securityMatcher("/notifications/me", "/notifications/*/read", "/ws/notifications")
                .csrf(csrf -> csrf.disable())
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers(request -> "GET".equals(request.getMethod())
                                && "/ws/notifications".equals(request.getRequestURI())
                                && "websocket".equalsIgnoreCase(request.getHeader("Upgrade"))).permitAll()
                        .requestMatchers(HttpMethod.GET, "/notifications/me").access(user("users.read"))
                        .requestMatchers(HttpMethod.PATCH, "/notifications/*/read").access(user("users.update"))
                        .anyRequest().denyAll())
                .oauth2ResourceServer(server -> server.jwt(withDefaults()))
                .exceptionHandling(errors -> errors.authenticationEntryPoint(new HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED)))
                .build();
    }

    private AuthorizationManager<RequestAuthorizationContext> user(String permission) {
        return (auth, ctx) -> new AuthorizationDecision(auth.get().getPrincipal() instanceof Jwt jwt
                && "user".equals(jwt.getClaimAsString("principal_type"))
                && jwt.getClaimAsStringList("permissions").contains(permission));
    }
}
