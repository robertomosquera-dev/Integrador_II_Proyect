package com.bup.account.application.port.in;

import com.bup.account.application.dto.AccountResponse;

public interface CreateAccountUseCase {

    /**
     * Crea la Account del usuario actual junto con su producto inicial. No recibe nada: el
     * usuario sale del contexto de autenticacion y el producto inicial lo fija el backend.
     */
    AccountResponse createAccount();
}
