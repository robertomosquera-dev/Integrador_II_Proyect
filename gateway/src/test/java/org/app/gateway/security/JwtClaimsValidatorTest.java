package org.app.gateway.security;

import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.Jwt;

import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JwtClaimsValidatorTest {

    private static final String AUDIENCE = "mobile-and-admin";
    private final JwtClaimsValidator validator = new JwtClaimsValidator(AUDIENCE);

    @Test
    void accepts_token_matching_user_service_contract() {
        assertFalse(validator.validate(jwt(
                "bd5d4f7e-c0ae-4dc6-a15b-46a263be8cb5", "user", List.of("users.read"),
                "Gateway Test", "token-id", List.of(AUDIENCE))).hasErrors());
        assertFalse(validator.validate(jwt(
                "bd5d4f7e-c0ae-4dc6-a15b-46a263be8cb5", "admin", List.of(),
                "Gateway Admin", "admin-token-id", List.of(AUDIENCE))).hasErrors());
    }

    @Test
    void rejects_subject_that_is_not_a_canonical_uuid() {
        assertInvalid(jwt("not-a-uuid", "user", List.of("users.read"), "Gateway Test", "token-id", List.of(AUDIENCE)));
    }

    @Test
    void rejects_unknown_principal_type() {
        assertInvalid(jwt("bd5d4f7e-c0ae-4dc6-a15b-46a263be8cb5", "service", List.of(),
                "Gateway Test", "token-id", List.of(AUDIENCE)));
        assertInvalid(jwt("bd5d4f7e-c0ae-4dc6-a15b-46a263be8cb5", List.of("user"), List.of(),
                "Gateway Test", "token-id", List.of(AUDIENCE)));
    }

    @Test
    void rejects_permissions_that_are_not_a_list() {
        assertInvalid(jwt("bd5d4f7e-c0ae-4dc6-a15b-46a263be8cb5", "user", "users.read",
                "Gateway Test", "token-id", List.of(AUDIENCE)));
    }

    @Test
    void rejects_permissions_with_non_string_elements() {
        assertInvalid(jwt("bd5d4f7e-c0ae-4dc6-a15b-46a263be8cb5", "user", List.of(7),
                "Gateway Test", "token-id", List.of(AUDIENCE)));
    }

    @Test
    void rejects_missing_or_blank_names() {
        assertInvalid(jwt("bd5d4f7e-c0ae-4dc6-a15b-46a263be8cb5", "user", List.of(),
                null, "token-id", List.of(AUDIENCE)));
        assertInvalid(jwt("bd5d4f7e-c0ae-4dc6-a15b-46a263be8cb5", "user", List.of(),
                "  ", "token-id", List.of(AUDIENCE)));
    }

    @Test
    void rejects_missing_or_blank_jti() {
        assertInvalid(jwt("bd5d4f7e-c0ae-4dc6-a15b-46a263be8cb5", "user", List.of(),
                "Gateway Test", null, List.of(AUDIENCE)));
        assertInvalid(jwt("bd5d4f7e-c0ae-4dc6-a15b-46a263be8cb5", "user", List.of(),
                "Gateway Test", " ", List.of(AUDIENCE)));
    }

    @Test
    void rejects_token_without_expected_audience() {
        assertInvalid(jwt("bd5d4f7e-c0ae-4dc6-a15b-46a263be8cb5", "user", List.of(),
                "Gateway Test", "token-id", List.of("another-audience")));
    }

    private static Jwt jwt(Object subject, Object principalType, Object permissions,
                           Object names, Object jti, List<String> audience) {
        var builder = Jwt.withTokenValue("test-token")
                .header("alg", "RS256")
                .issuer("https://user.example.test")
                .audience(audience)
                .issuedAt(Instant.parse("2026-01-01T00:00:00Z"))
                .expiresAt(Instant.parse("2026-01-01T00:10:00Z"));
        if (subject != null) builder.subject(subject.toString());
        if (principalType != null) builder.claim("principal_type", principalType);
        if (permissions != null) builder.claim("permissions", permissions);
        if (names != null) builder.claim("names", names);
        if (jti != null) builder.claim("jti", jti);
        return builder.build();
    }

    private void assertInvalid(Jwt jwt) {
        var result = validator.validate(jwt);
        assertTrue(result.hasErrors());
        assertEquals("invalid_token", result.getErrors().iterator().next().getErrorCode());
    }
}
