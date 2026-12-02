package com.bup.account.infrastructure.controller;

import com.bup.account.application.dto.AccountResponse;
import com.bup.account.application.dto.CreditProductRequest;
import com.bup.account.application.dto.PageResponse;
import com.bup.account.application.dto.ProductMovementResponse;
import com.bup.account.application.dto.ProductResponse;
import com.bup.account.application.dto.StatusChangeResponse;
import com.bup.account.application.dto.UpdateAccountStatusRequest;
import com.bup.account.application.port.in.ChangeAccountStatusUseCase;
import com.bup.account.application.port.in.CreditProductUseCase;
import com.bup.account.application.port.in.GetAccountByUserUseCase;
import com.bup.account.application.port.in.GetTransactionsUseCase;
import com.bup.account.infrastructure.security.AdminAccessGuard;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.util.UUID;

/** Consultas administrativas y abono de prueba para ejercitar transferencias. */
@RestController
@RequestMapping("/admin")
@RequiredArgsConstructor
public class AdminController {

    private final CreditProductUseCase creditProductUseCase;

    private final GetTransactionsUseCase getTransactionsUseCase;

    private final GetAccountByUserUseCase getAccountByUserUseCase;

    private final ChangeAccountStatusUseCase changeAccountStatusUseCase;

    private final AdminAccessGuard adminAccessGuard;

    @GetMapping("/users/{userId}/account")
    public ResponseEntity<AccountResponse> accountByUserId(
            @PathVariable UUID userId,
            @RequestHeader(name = "X-Admin-Token", required = false) String adminToken) {
        adminAccessGuard.requireAuthorized(adminToken);
        return ResponseEntity.ok(getAccountByUserUseCase.getAccountByUserId(userId));
    }

    @PatchMapping("/users/{userId}/accounts/{accountId}/status")
    public ResponseEntity<StatusChangeResponse> changeAccountStatus(
            @PathVariable UUID userId,
            @PathVariable UUID accountId,
            @RequestHeader(name = "X-Admin-Token", required = false) String adminToken,
            @RequestHeader(name = "X-Account-Owner-Email", required = false) String ownerEmail,
            @Valid @RequestBody UpdateAccountStatusRequest request) {
        adminAccessGuard.requireAuthorized(adminToken);
        if (ownerEmail == null || ownerEmail.isBlank()) {
            throw new IllegalArgumentException("Account owner email is required");
        }
        return ResponseEntity.ok(changeAccountStatusUseCase.changeStatusByAdmin(
                userId, accountId, ownerEmail, request));
    }

    @PostMapping("/products/{productId}/credit")
    public ResponseEntity<ProductResponse> credit(@PathVariable UUID productId,
                                                  @RequestHeader(name = "X-Admin-Token", required = false) String adminToken,
                                                  @Valid @RequestBody CreditProductRequest request) {
        adminAccessGuard.requireAuthorized(adminToken);
        return ResponseEntity.ok(creditProductUseCase.creditProduct(productId, request));
    }

    @GetMapping("/transactions")
    public ResponseEntity<PageResponse<ProductMovementResponse>> transactions(
            @RequestParam(required = false) BigDecimal minAmount,
            @RequestParam(required = false) BigDecimal maxAmount,
            @RequestHeader(name = "X-Admin-Token", required = false) String adminToken,
            @PageableDefault(size = 20, sort = "createdAt", direction = Sort.Direction.DESC) Pageable pageable) {

        adminAccessGuard.requireAuthorized(adminToken);
        return ResponseEntity.ok(getTransactionsUseCase.getTransactions(minAmount, maxAmount, pageable));
    }
}
