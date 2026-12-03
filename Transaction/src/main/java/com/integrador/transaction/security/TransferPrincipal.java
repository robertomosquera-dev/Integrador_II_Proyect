package com.integrador.transaction.security;
import org.springframework.security.oauth2.jwt.Jwt;
import java.util.UUID;
public final class TransferPrincipal {
 private TransferPrincipal() {}
 public static UUID subject(Jwt jwt) { return UUID.fromString(jwt.getSubject()); }
}
