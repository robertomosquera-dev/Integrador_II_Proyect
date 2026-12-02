package com.bup.account.application.port.in;

import com.bup.account.application.dto.CreditProductRequest;
import com.bup.account.application.dto.ProductResponse;

import java.util.UUID;

/**
 * Abono sin origen, para la vista de administrador. Es una herramienta de pruebas: como todos
 * los productos nacen con saldo 0, sin esto no hay forma de ejercitar las transferencias.
 */
public interface CreditProductUseCase {

    ProductResponse creditProduct(UUID productId, CreditProductRequest request);
}
