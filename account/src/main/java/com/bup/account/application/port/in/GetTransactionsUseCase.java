package com.bup.account.application.port.in;

import com.bup.account.application.dto.ProductMovementResponse;
import com.bup.account.application.dto.PageResponse;
import org.springframework.data.domain.Pageable;

import java.math.BigDecimal;

/**
 * Consulta administrativa del flujo global de transacciones. Solo lectura: no crea, no modifica
 * y no elimina nada.
 */
public interface GetTransactionsUseCase {

    /**
     * @param minAmount limite inferior del importe, opcional
     * @param maxAmount limite superior del importe, opcional
     */
    PageResponse<ProductMovementResponse> getTransactions(BigDecimal minAmount,
                                                          BigDecimal maxAmount,
                                                          Pageable pageable);
}
