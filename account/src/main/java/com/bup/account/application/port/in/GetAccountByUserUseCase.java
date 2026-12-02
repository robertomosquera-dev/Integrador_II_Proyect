package com.bup.account.application.port.in;

import com.bup.account.application.dto.AccountResponse;

import java.util.UUID;

public interface GetAccountByUserUseCase {

    AccountResponse getAccountByUserId(UUID userId);
}
