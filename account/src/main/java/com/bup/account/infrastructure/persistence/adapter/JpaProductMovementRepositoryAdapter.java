package com.bup.account.infrastructure.persistence.adapter;

import com.bup.account.application.port.out.ProductMovementRepositoryPort;
import com.bup.account.domain.model.ProductMovement;
import com.bup.account.infrastructure.mapper.ProductMovementPersistenceMapper;
import com.bup.account.infrastructure.persistence.entity.ProductMovementEntity;
import com.bup.account.infrastructure.persistence.repository.SpringDataProductMovementRepository;
import lombok.RequiredArgsConstructor;
import com.bup.account.infrastructure.event.MovementOutbox;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
@RequiredArgsConstructor
public class JpaProductMovementRepositoryAdapter implements ProductMovementRepositoryPort {

    private final SpringDataProductMovementRepository repository;

    private final ProductMovementPersistenceMapper mapper;
    private final MovementOutbox outbox;

    @Override
    @Transactional
    public ProductMovement create(ProductMovement movement) {
        ProductMovementEntity entity = mapper.toEntity(movement);
        entity = repository.saveAndFlush(entity);
        ProductMovement saved = mapper.toDomain(entity);
        outbox.append(saved);
        return saved;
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
    public Page<ProductMovement> findByProductId(UUID productId, Pageable pageable) {
        return repository.findByProduct_Id(productId, pageable).map(mapper::toDomain);
    }

    @Override
    public Optional<ProductMovement> findByProductIdAndOperationId(UUID productId, UUID operationId) {
        return repository.findByProduct_IdAndOperationId(productId, operationId).map(mapper::toDomain);
    }

    @Override
    public Page<ProductMovement> findAll(BigDecimal minAmount, BigDecimal maxAmount, Pageable pageable) {
        return repository.findAllFiltered(minAmount, maxAmount, pageable).map(mapper::toDomain);
    }
}
