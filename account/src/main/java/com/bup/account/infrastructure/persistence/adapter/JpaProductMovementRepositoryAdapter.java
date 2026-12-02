package com.bup.account.infrastructure.persistence.adapter;

import com.bup.account.application.port.out.ProductMovementRepositoryPort;
import com.bup.account.domain.model.ProductMovement;
import com.bup.account.infrastructure.mapper.ProductMovementPersistenceMapper;
import com.bup.account.infrastructure.persistence.entity.ProductMovementEntity;
import com.bup.account.infrastructure.persistence.repository.SpringDataProductMovementRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import java.math.BigDecimal;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.UUID;


@Repository
@RequiredArgsConstructor
public class JpaProductMovementRepositoryAdapter implements ProductMovementRepositoryPort {

    private final SpringDataProductMovementRepository repository;

    private final ProductMovementPersistenceMapper mapper;

    @Override
    public ProductMovement create(ProductMovement movement) {
        ProductMovementEntity entity = mapper.toEntity(movement);
        entity = repository.saveAndFlush(entity);
        return mapper.toDomain(entity);
    }

    @Override
    public List<ProductMovement> findByProductId(UUID productId) {
        // Se reutiliza la consulta paginada que ya existia, que es la que fija la convencion
        // de orden (createdAt descendente), sin paginar.
        return repository.findByProduct_IdOrderByCreatedAtDesc(productId, Pageable.unpaged())
                .getContent()
                .stream()
                .map(mapper::toDomain)
                .toList();
    }

    @Override
    public Page<ProductMovement> findAll(BigDecimal minAmount, BigDecimal maxAmount, Pageable pageable) {
        return repository.findAllFiltered(minAmount, maxAmount, pageable).map(mapper::toDomain);
    }
}
