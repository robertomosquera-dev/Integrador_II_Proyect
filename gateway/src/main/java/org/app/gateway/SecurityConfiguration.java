package org.app.gateway;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.converter.RsaKeyConverters;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtIssuerValidator;
import org.springframework.security.oauth2.jwt.JwtTimestampValidator;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.HttpStatusEntryPoint;

import java.util.List;
import java.util.UUID;

@Configuration
@EnableWebSecurity
public class SecurityConfiguration {
    @Bean
    JwtDecoder gatewayJwtDecoder(@Value("${gateway.security.public-key}") Resource publicKey,
                                 @Value("${gateway.security.issuer}") String issuer,
                                 @Value("${gateway.security.audience}") String audience) throws Exception {
        try (var input = publicKey.getInputStream()) {
            return jwtDecoder(RsaKeyConverters.x509().convert(input), issuer, audience);
        }
    }

    static JwtDecoder jwtDecoder(java.security.interfaces.RSAPublicKey publicKey, String issuer, String audience) {
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withPublicKey(publicKey)
                .signatureAlgorithm(SignatureAlgorithm.RS256).build();
        OAuth2TokenValidator<Jwt> contract = jwt -> {
            try {
                String subject = jwt.getSubject();
                Object type = jwt.getClaims().get("principal_type");
                Object permissions = jwt.getClaims().get("permissions");
                Object names = jwt.getClaims().get("names");
                Object jti = jwt.getClaims().get("jti");
                if (subject == null || !UUID.fromString(subject).toString().equalsIgnoreCase(subject)
                        || !("user".equals(type) || "admin".equals(type))
                        || !(permissions instanceof List<?> list) || list.stream().anyMatch(value -> !(value instanceof String))
                        || !(names instanceof String name) || name.isBlank()
                        || !(jti instanceof String id) || id.isBlank()
                        || !jwt.getAudience().contains(audience)) {
                    throw new IllegalArgumentException("JWT claims do not match the issuer contract");
                }
                return OAuth2TokenValidatorResult.success();
            } catch (RuntimeException invalid) {
                return OAuth2TokenValidatorResult.failure(new OAuth2Error("invalid_token", "Invalid token claims", null));
            }
        };
        decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(new JwtTimestampValidator(),
                new JwtIssuerValidator(issuer), contract));
        return decoder;
    }

    @Bean
    SecurityFilterChain gatewaySecurity(HttpSecurity http) throws Exception {
        return http.csrf(csrf -> csrf.disable())
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(requests -> requests
                        .requestMatchers("/internal/**", "/api/user/internal/**", "/api/account/internal/**").denyAll()
                        .requestMatchers("/openapi/user", "/openapi/account", "/swagger-ui/**", "/swagger-ui.html",
                                "/v3/api-docs/swagger-config", "/webjars/**").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/user/auth/register/user",
                                "/api/user/auth/login/credentials/user", "/api/user/auth/login/credentials/admin",
                                "/api/user/auth/login/face", "/api/user/auth/device-change/request",
                                "/api/user/auth/device-change/confirm").permitAll()
                        .requestMatchers(HttpMethod.PATCH, "/api/user/auth/users/*/verify").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/user/auth/users/*/activation-code").permitAll()
                        .anyRequest().authenticated())
                .exceptionHandling(errors -> errors
                        .authenticationEntryPoint(new HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED))
                        .accessDeniedHandler((request, response, exception) -> response.setStatus(HttpStatus.FORBIDDEN.value())))
                .oauth2ResourceServer(resource -> resource.jwt(jwt -> {}))
                .build();
    }
}
