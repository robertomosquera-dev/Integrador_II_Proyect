package com.bup.account.infrastructure.security;

import com.bup.account.application.port.out.AuthenticatedPrincipal;
import com.bup.account.application.port.out.CurrentUserPort;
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
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtIssuerValidator;
import org.springframework.security.oauth2.jwt.JwtTimestampValidator;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.intercept.AuthorizationFilter;
import org.springframework.security.web.access.intercept.RequestAuthorizationContext;
import org.springframework.security.web.authentication.HttpStatusEntryPoint;

import java.security.interfaces.RSAPublicKey;
import java.time.Duration;
import java.util.List;
import java.util.UUID;

@Configuration
@EnableWebSecurity
public class SecurityConfig {

    @Bean
    JwtDecoder jwtDecoder(
            @Value("${account.security.public-key}") Resource key,
            @Value("${account.security.issuer}") String issuer,
            @Value("${account.security.audience}") String audience) throws Exception {
        try (var stream = key.getInputStream()) {
            return decoder(RsaKeyConverters.x509().convert(stream), issuer, audience);
        }
    }

    public static JwtDecoder decoder(RSAPublicKey key, String issuer, String audience) {
        var decoder = NimbusJwtDecoder.withPublicKey(key)
                .signatureAlgorithm(SignatureAlgorithm.RS256)
                .build();
        OAuth2TokenValidator<Jwt> claimsValidator = jwt -> validateClaims(jwt, audience);
        decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(
                new JwtTimestampValidator(Duration.ZERO),
                new JwtIssuerValidator(issuer),
                claimsValidator));
        return decoder;
    }

    private static OAuth2TokenValidatorResult validateClaims(Jwt jwt, String audience) {
        try {
            String subject = jwt.getSubject();
            if (subject == null || !UUID.fromString(subject).toString().equalsIgnoreCase(subject)
                    || !List.of("user", "admin").contains(jwt.getClaim("principal_type"))
                    || !(jwt.getClaims().get("permissions") instanceof List<?> permissions)
                    || permissions.stream().anyMatch(permission -> !(permission instanceof String))
                    || !(jwt.getClaims().get("names") instanceof String name) || name.isBlank()
                    || jwt.getExpiresAt() == null || jwt.getIssuedAt() == null
                    || !(jwt.getClaims().get("jti") instanceof String jti) || jti.isBlank()
                    || !jwt.getAudience().contains(audience)
                    || (jwt.hasClaim("email") && !(jwt.getClaims().get("email") instanceof String))) {
                throw new IllegalArgumentException("JWT claims do not match the User Service contract");
            }
            return OAuth2TokenValidatorResult.success();
        } catch (RuntimeException invalidClaims) {
            return OAuth2TokenValidatorResult.failure(
                    new OAuth2Error("invalid_token", "Invalid token claims", null));
        }
    }

    @Bean
    @Order(1)
    SecurityFilterChain internal(
            HttpSecurity http,
            @Value("${account.internal-token:}") String secret) throws Exception {
        return http.securityMatcher("/internal/**")
                .csrf(csrf -> csrf.disable())
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .addFilterBefore(new InternalTokenFilter(secret), AuthorizationFilter.class)
                .authorizeHttpRequests(authorize -> authorize.anyRequest().authenticated())
                .exceptionHandling(errors -> errors.authenticationEntryPoint(
                        new HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED)))
                .build();
    }

    @Bean
    SecurityFilterChain api(HttpSecurity http, CurrentUserPort currentUserPort) throws Exception {
        return http.csrf(csrf -> csrf.disable())
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(authorize -> authorize
                        .dispatcherTypeMatchers(jakarta.servlet.DispatcherType.ERROR).permitAll()
                        .requestMatchers(request -> "GET".equals(request.getMethod())
                                && "/ws/account".equals(request.getRequestURI())
                                && "websocket".equalsIgnoreCase(request.getHeader("Upgrade"))).permitAll()
                        .requestMatchers("/docs", "/docs/**", "/scalar/**", "/v3/api-docs/**").permitAll()
                        .requestMatchers(HttpMethod.GET, "/admin/**")
                        .access(access("admin", "admins.read", currentUserPort))
                        .requestMatchers("/admin/**")
                        .access(access("admin", "users.status.manage", currentUserPort))
                        .requestMatchers(HttpMethod.PATCH, "/accounts/*/status", "/products/*/status")
                        .access(access("user", "users.status.update", currentUserPort))
                        .requestMatchers(HttpMethod.GET, "/accounts/**", "/products/**")
                        .access(access("user", "users.read", currentUserPort))
                        .requestMatchers("/accounts/**", "/products/**", "/transfers")
                        .access(access("user", "users.update", currentUserPort))
                        .anyRequest().denyAll())
                .oauth2ResourceServer(resourceServer -> resourceServer.jwt(jwt -> { }))
                .build();
    }

    private static AuthorizationManager<RequestAuthorizationContext> access(
            String requiredPrincipalType,
            String requiredPermission,
            CurrentUserPort currentUserPort) {
        return (authentication, context) -> {
            var currentAuthentication = authentication.get();
            if (!currentAuthentication.isAuthenticated()
                    || !(currentAuthentication.getPrincipal() instanceof Jwt)) {
                return new AuthorizationDecision(false);
            }

            AuthenticatedPrincipal principal = currentUserPort.getCurrentPrincipal();
            boolean allowed = requiredPrincipalType.equals(principal.principalType())
                    && principal.hasPermission(requiredPermission);
            return new AuthorizationDecision(allowed);
        };
    }
}
