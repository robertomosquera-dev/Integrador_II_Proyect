package com.integrador.transaction.security;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.Resource;
import org.springframework.security.converter.RsaKeyConverters;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtIssuerValidator;
import org.springframework.security.oauth2.jwt.JwtTimestampValidator;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;

@Configuration
public class JwtConfiguration {

    @Bean
    JwtDecoder transactionJwtDecoder(
            @Value("${transaction.security.public-key}") Resource publicKey,
            @Value("${transaction.security.issuer}") String issuer,
            @Value("${transaction.security.audience}") String audience)
            throws Exception {
        try (var input = publicKey.getInputStream()) {
            var rsaPublicKey = RsaKeyConverters.x509().convert(input);
            NimbusJwtDecoder decoder =
                    NimbusJwtDecoder.withPublicKey(rsaPublicKey)
                            .signatureAlgorithm(SignatureAlgorithm.RS256)
                            .build();

            decoder.setJwtValidator(
                    new DelegatingOAuth2TokenValidator<>(
                            new JwtTimestampValidator(),
                            new JwtIssuerValidator(issuer),
                            new JwtClaimsValidator(audience)));
            return decoder;
        }
    }
}
