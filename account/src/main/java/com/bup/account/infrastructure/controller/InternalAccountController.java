package com.bup.account.infrastructure.controller;

import com.bup.account.application.dto.AccountResponse;
import com.bup.account.application.dto.ProvisionAccountRequest;
import com.bup.account.application.port.in.ProvisionAccountUseCase;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import java.util.UUID;

@RestController
@RequestMapping("/internal/accounts")
@RequiredArgsConstructor
public class InternalAccountController {
    private final ProvisionAccountUseCase provision;

    @PutMapping("/{userId}")
    public AccountResponse ensure(@PathVariable UUID userId, @Valid @RequestBody ProvisionAccountRequest request) {
        return provision.provisionAccount(userId, request);
    }
}
