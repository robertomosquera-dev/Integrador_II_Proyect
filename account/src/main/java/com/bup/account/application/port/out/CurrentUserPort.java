package com.bup.account.application.port.out;

import java.util.UUID;

/** Provee al caso de uso el principal autenticado que ejecuta la solicitud. */
public interface CurrentUserPort {

    AuthenticatedPrincipal getCurrentPrincipal();

    UUID getCurrentUserId();

    String getCurrentUserEmail();

    String getCurrentUserFullName();
}
