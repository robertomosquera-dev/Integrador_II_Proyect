package com.bup.account.application.dto;

import java.util.UUID;

/** Contrato recibido desde User API al registrar una cuenta. */
public record UserResponse(
        UUID userId,
        String firstName,
        String lastName
) {
}
