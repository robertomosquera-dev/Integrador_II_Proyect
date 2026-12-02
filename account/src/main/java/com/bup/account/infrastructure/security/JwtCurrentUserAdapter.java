package com.bup.account.infrastructure.security;

import com.bup.account.application.port.out.AuthenticatedPrincipal;
import com.bup.account.application.port.out.CurrentUserPort;
import org.springframework.security.authentication.AuthenticationCredentialsNotFoundException;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Component;

import java.util.UUID;

@Component
public class JwtCurrentUserAdapter implements CurrentUserPort {

    @Override
    public AuthenticatedPrincipal getCurrentPrincipal() {
        Jwt jwt = currentJwt();
        return new AuthenticatedPrincipal(
                UUID.fromString(jwt.getSubject()),
                jwt.getClaimAsString("principal_type"),
                jwt.getClaimAsStringList("permissions"),
                jwt.getClaimAsString("email"),
                jwt.getClaimAsString("names"));
    }

    @Override
    public UUID getCurrentUserId() {
        return getCurrentPrincipal().subjectId();
    }

    @Override
    public String getCurrentUserEmail() {
        return getCurrentPrincipal().email();
    }

    @Override
    public String getCurrentUserFullName() {
        return getCurrentPrincipal().fullName();
    }

    private Jwt currentJwt() {
        var authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || !(authentication.getPrincipal() instanceof Jwt jwt)) {
            throw new AuthenticationCredentialsNotFoundException("Bearer authentication required");
        }
        return jwt;
    }
}
