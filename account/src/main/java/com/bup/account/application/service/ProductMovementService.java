package com.bup.account.application.service;

import com.bup.account.application.dto.PageResponse;
import com.bup.account.application.dto.ProductMovementResponse;
import com.bup.account.application.mapper.ProductMovementDtoMapper;
import com.bup.account.application.port.in.GetTransactionsUseCase;
import com.bup.account.application.port.out.ProductMovementRepositoryPort;
import com.bup.account.domain.model.ProductMovement;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;

@Service
@RequiredArgsConstructor
public class ProductMovementService implements GetTransactionsUseCase {

    private final ProductMovementRepositoryPort productMovementRepositoryPort;

    private final ProductMovementDtoMapper productMovementDtoMapper;

    /**
     * Consulta global para la tabla del administrador. Es de solo lectura: no toca ningun dato,
     * de ahi el {@code readOnly}.
     */
    @Override
    @Transactional(readOnly = true)
    public PageResponse<ProductMovementResponse> getTransactions(BigDecimal minAmount,
                                                                 BigDecimal maxAmount,
                                                                 Pageable pageable) {

        Page<ProductMovement> page = productMovementRepositoryPort.findAll(minAmount, maxAmount, pageable);

        return PageResponse.<ProductMovementResponse>builder()
                .content(productMovementDtoMapper.toResponseList(page.getContent()))
                .page(page.getNumber())
                .size(page.getSize())
                .totalElements(page.getTotalElements())
                .totalPages(page.getTotalPages())
                .build();
    }
}
