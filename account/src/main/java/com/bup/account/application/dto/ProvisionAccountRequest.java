package com.bup.account.application.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record ProvisionAccountRequest(
        @NotBlank @Size(max = 255) String ownerFullName,
        @Email @Size(max = 255) String email) {
}
