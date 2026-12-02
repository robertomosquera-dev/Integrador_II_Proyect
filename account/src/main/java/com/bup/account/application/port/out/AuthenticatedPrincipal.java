package com.bup.account.application.port.out;

import java.util.List;
import java.util.UUID;

/** Identidad y claims de usuario extraídos de un JWT ya validado. */
public record AuthenticatedPrincipal(
        UUID subjectId,
        String principalType,
        List<String> permissions,
        String email,
        String fullName) {

    public AuthenticatedPrincipal {
        permissions = List.copyOf(permissions);
    }

    public boolean hasPermission(String permission) {
        return permissions.contains(permission);
    }
}
