package com.bup.account.application.port.in;

import com.bup.account.application.dto.AccountResponse;
import com.bup.account.application.dto.ProvisionAccountRequest;
import java.util.UUID;

public interface ProvisionAccountUseCase {
    AccountResponse provisionAccount(UUID userId, ProvisionAccountRequest request);
}
