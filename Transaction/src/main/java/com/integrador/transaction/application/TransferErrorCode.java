package com.integrador.transaction.application;

import lombok.AllArgsConstructor;
import lombok.Getter;

@Getter
@AllArgsConstructor
public enum TransferErrorCode {
    INVALID_AMOUNT("El monto ingresado no es válido"),
    INVALID_ACCOUNT("La cuenta ingresada no es válida"),
    ACCOUNT_NOT_FOUND("La cuenta no existe"),
    ACCOUNT_BLOCKED("La cuenta se encuentra bloqueada"),
    INSUFFICIENT_FUNDS("Saldo insuficiente"),
    LIMIT_EXCEEDED("Se excedió el límite permitido"),
    UNAUTHORIZED("No autorizado para realizar la operación"),
    DUPLICATE_TRANSFER("La transferencia ya fue procesada"),
    INVALID_STATUS_TRANSITION("La transferencia no puede cambiar al estado solicitado"),
    TIMEOUT("Tiempo de espera agotado"),
    INTERNAL_ERROR("Error interno, intenta nuevamente");
    private final String defaultMessage;
}
