package com.bup.account.application.port.in;

import com.bup.account.application.dto.AccountSummaryResponse;

public interface GetAccountSummaryUseCase {
    AccountSummaryResponse getSummary();
}
