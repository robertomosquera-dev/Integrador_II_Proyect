package com.bup.account.infrastructure.controller;

import com.bup.account.application.dto.AccountResponse;
import com.bup.account.application.dto.AccountSummaryResponse;
import com.bup.account.application.dto.AccountStatusHistoryResponse;
import com.bup.account.application.dto.StatusChangeResponse;
import com.bup.account.application.dto.UpdateAccountStatusRequest;
import com.bup.account.application.port.in.ChangeAccountStatusUseCase;
import com.bup.account.application.port.in.CreateAccountUseCase;
import com.bup.account.application.port.in.GetAccountStatusHistoryUseCase;
import com.bup.account.application.port.in.GetAccountSummaryUseCase;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.util.UriComponentsBuilder;

import java.net.URI;
import java.util.List;
import java.util.UUID;


@RestController
@RequestMapping("/accounts")
@RequiredArgsConstructor
public class AccountController {

    private final CreateAccountUseCase createAccountUseCase;

    private final ChangeAccountStatusUseCase changeAccountStatusUseCase;

    private final GetAccountStatusHistoryUseCase getAccountStatusHistoryUseCase;

    private final GetAccountSummaryUseCase getAccountSummaryUseCase;

    @GetMapping("/me/summary")
    public ResponseEntity<AccountSummaryResponse> summary() {
        return ResponseEntity.ok(getAccountSummaryUseCase.getSummary());
    }

    @PostMapping
    public ResponseEntity<AccountResponse> create(UriComponentsBuilder uriBuilder) {

        AccountResponse response = createAccountUseCase.createAccount();

        URI location = uriBuilder.path("/accounts/{id}")
                .buildAndExpand(response.id())
                .toUri();

        return ResponseEntity.created(location).body(response);
    }

    /** El propietario pausa o reactiva voluntariamente su cuenta. */
    @PatchMapping("/{accountId}/status")
    public ResponseEntity<StatusChangeResponse> changeStatus(@PathVariable UUID accountId,
                                                             @Valid @RequestBody UpdateAccountStatusRequest request) {
        return ResponseEntity.ok(changeAccountStatusUseCase.changeStatusInactiveByUser(accountId, request));
    }

    /** Auditoria de estados de la cuenta, del cambio mas reciente al mas antiguo. */
    @GetMapping("/{accountId}/status-history")
    public ResponseEntity<List<AccountStatusHistoryResponse>> statusHistory(@PathVariable UUID accountId) {
        return ResponseEntity.ok(getAccountStatusHistoryUseCase.getStatusHistory(accountId));
    }
}
