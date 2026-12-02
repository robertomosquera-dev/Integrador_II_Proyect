package com.bup.account.infrastructure.security;

import com.bup.account.application.port.out.CurrentUserPort;
import org.springframework.stereotype.Component;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.authentication.AuthenticationCredentialsNotFoundException;
import org.springframework.security.oauth2.jwt.Jwt;
import java.util.UUID;

@Component
public class JwtCurrentUserAdapter implements CurrentUserPort {
    private Jwt jwt() {
        var auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !(auth.getPrincipal() instanceof Jwt jwt)) throw new AuthenticationCredentialsNotFoundException("Bearer authentication required");
        return jwt;
    }
    public UUID getCurrentUserId() { return UUID.fromString(jwt().getSubject()); }
    public String getCurrentUserEmail() { return jwt().getClaimAsString("email"); }
    public String getCurrentUserFullName() { return jwt().getClaimAsString("names"); }
}
