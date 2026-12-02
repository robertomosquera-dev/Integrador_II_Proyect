package com.bup.account.support.data;

import com.bup.account.domain.model.Account;
import com.bup.account.domain.model.AccountStatus;

import java.time.LocalDateTime;
import java.util.UUID;

public final class AccountTestData {
    public static final UUID USER_ID = UUID.fromString("00000000-0000-0000-0000-000000000001");
    public static final UUID ACCOUNT_ID = UUID.fromString("00000000-0000-0000-0000-000000000101");

    private AccountTestData() { }

    public static Account.AccountBuilder activeAccount() {
        return Account.builder().id(ACCOUNT_ID).userId(USER_ID).ownerFullName("Titular Prueba")
                .status(AccountStatus.ACTIVE).openedAt(LocalDateTime.of(2026, 1, 1, 10, 0));
    }
}
