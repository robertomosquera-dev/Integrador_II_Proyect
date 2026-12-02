package com.bup.account.support.security;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import java.security.*;
import java.security.interfaces.RSAPublicKey;
import java.nio.file.*;
import java.time.Instant;
import java.util.*;

public final class TestAuth {
    public static final String ISSUER = "test-user-service";
    public static final String AUDIENCE = "test-account";
    public static final String INTERNAL_TOKEN = UUID.randomUUID().toString();
    public static final UUID ADMIN = UUID.fromString("00000000-0000-0000-0000-000000000010");
    public static final KeyPair KEYS = keys();
    public static final String PUBLIC_KEY = publicFile();
    private TestAuth() { }
    public static KeyPair keys() {
        try { var g = KeyPairGenerator.getInstance("RSA"); g.initialize(2048); return g.generateKeyPair(); }
        catch (Exception e) { throw new IllegalStateException(e); }
    }
    private static String publicFile() {
        try {
            Path p = Files.createTempFile("account-test-public-", ".pem"); p.toFile().deleteOnExit();
            Files.writeString(p, "-----BEGIN PUBLIC KEY-----\n" + Base64.getMimeEncoder(64, new byte[]{10})
                    .encodeToString(KEYS.getPublic().getEncoded()) + "\n-----END PUBLIC KEY-----\n");
            return p.toUri().toString();
        } catch (Exception e) { throw new IllegalStateException(e); }
    }
    public static String token(UUID id, String type, List<String> permissions, Map<String,Object> overrides, KeyPair key) {
        try {
            var b = new JWTClaimsSet.Builder().subject(id.toString()).issuer(ISSUER).audience(AUDIENCE)
                    .jwtID(UUID.randomUUID().toString()).issueTime(new Date())
                    .expirationTime(Date.from(Instant.now().plusSeconds(600)))
                    .claim("principal_type", type).claim("permissions", permissions)
                    .claim("names", "Titular Prueba").claim("email", "titular@bup.test");
            overrides.forEach(b::claim);
            var jwt = new SignedJWT(new JWSHeader(JWSAlgorithm.RS256), b.build());
            jwt.sign(new RSASSASigner(key.getPrivate())); return jwt.serialize();
        } catch (Exception e) { throw new IllegalStateException(e); }
    }
    public static String token(UUID id, boolean admin) {
        return token(id, admin ? "admin" : "user", admin ? List.of("admins.read", "users.status.manage")
                : List.of("users.read", "users.update", "users.status.update"), Map.of(), KEYS);
    }
    public static RequestPostProcessor namedUser(UUID id, String name) {
        return r -> { r.removeHeader("Authorization"); r.addHeader("Authorization", "Bearer " + token(id,"user",List.of("users.read","users.update","users.status.update"),Map.of("names",name),KEYS)); return r; };
    }
    public static RequestPostProcessor user(UUID id) { return r -> { r.removeHeader("Authorization"); r.addHeader("Authorization", "Bearer " + token(id, false)); return r; }; }
    public static RequestPostProcessor admin(UUID id) { return r -> { r.removeHeader("Authorization"); r.addHeader("Authorization", "Bearer " + token(id, true)); return r; }; }
    public static RequestPostProcessor admin() { return admin(ADMIN); }
    public static org.springframework.security.core.Authentication authentication(UUID id) {
        var decoder = com.bup.account.infrastructure.security.SecurityConfig.decoder((RSAPublicKey) KEYS.getPublic(), ISSUER, AUDIENCE);
        return new org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken(decoder.decode(token(id, false)));
    }
}
