package com.bup.account.application.dto;

import lombok.Builder;

import java.util.List;

/**
 * Pagina de resultados con lo que el frontend necesita para construir su paginador. La
 * paginacion la resuelve la base de datos; esto solo transporta el resultado.
 */
@Builder
public record PageResponse<T>(
        List<T> content,
        int page,
        int size,
        long totalElements,
        int totalPages
) {
}
