package com.bup.account.infrastructure.security;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

@Component
public class AdminAccessGuard {

    private final String adminToken;

    public AdminAccessGuard(@Value("${ACCOUNT_ADMIN_TOKEN:}") String adminToken) {
        this.adminToken = adminToken;
    }

    public void requireAuthorized(String suppliedToken) {
        if (suppliedToken == null || adminToken.isBlank() || !MessageDigest.isEqual(
                adminToken.getBytes(StandardCharsets.UTF_8),
                suppliedToken.getBytes(StandardCharsets.UTF_8))) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Administrative permission required");
        }
    }
}
