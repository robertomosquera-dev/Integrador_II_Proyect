package com.integrador.transaction.security;

import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jwt.Jwt;

import java.util.List;
import java.util.UUID;

public class JwtClaimsValidator implements OAuth2TokenValidator<Jwt> {

    private static final String INVALID_TOKEN = "invalid_token";
    private static final String PRINCIPAL_TYPE = "principal_type";
    private static final String PERMISSIONS = "permissions";
    private static final String NAMES = "names";
    private static final String JWT_ID = "jti";

    private final String expectedAudience;

    public JwtClaimsValidator(String expectedAudience) {
        this.expectedAudience = expectedAudience;
    }

    @Override
    public OAuth2TokenValidatorResult validate(Jwt jwt) {
        if (jwt.getExpiresAt() == null
                || !hasCanonicalUuidSubject(jwt.getSubject())
                || !hasAllowedPrincipalType(jwt.getClaims().get(PRINCIPAL_TYPE))
                || !hasStringPermissions(jwt.getClaims().get(PERMISSIONS))
                || !isNonBlankText(jwt.getClaims().get(NAMES))
                || !isNonBlankText(jwt.getClaims().get(JWT_ID))
                || !hasExpectedAudience(jwt)) {
            return invalidToken();
        }
        return OAuth2TokenValidatorResult.success();
    }

    private boolean hasCanonicalUuidSubject(String subject) {
        if (subject == null) {
            return false;
        }
        try {
            return UUID.fromString(subject).toString().equalsIgnoreCase(subject);
        } catch (IllegalArgumentException invalidUuid) {
            return false;
        }
    }

    private boolean hasAllowedPrincipalType(Object principalType) {
        return "user".equals(principalType) || "admin".equals(principalType);
    }

    private boolean hasStringPermissions(Object permissions) {
        return permissions instanceof List<?> list
                && list.stream().allMatch(String.class::isInstance);
    }

    private boolean isNonBlankText(Object value) {
        return value instanceof String text && !text.isBlank();
    }

    private boolean hasExpectedAudience(Jwt jwt) {
        return jwt.getAudience() != null && jwt.getAudience().contains(expectedAudience);
    }

    private OAuth2TokenValidatorResult invalidToken() {
        return OAuth2TokenValidatorResult.failure(
                new OAuth2Error(INVALID_TOKEN, "Invalid token claims", null));
    }
}
