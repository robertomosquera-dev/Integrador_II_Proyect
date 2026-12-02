package com.bup.account.application.port.out;

import java.util.UUID;

/**
 * Usuario autenticado que ejecuta la operacion actual.
 * <p>
 * Los casos de uso obtienen el {@code userId} por aqui y nunca desde un DTO ni desde la URL, de
 * modo que sustituir la implementacion simulada por una que lea el JWT no obliga a tocar la
 * logica de negocio de Account ni de Product.
 */
public interface CurrentUserPort {

    UUID getCurrentUserId();

    String getCurrentUserEmail();

    String getCurrentUserFullName();
}
