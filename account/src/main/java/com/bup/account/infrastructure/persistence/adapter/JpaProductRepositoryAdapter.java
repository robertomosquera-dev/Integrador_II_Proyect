package com.bup.account.infrastructure.persistence.adapter;

import com.bup.account.application.port.out.ProductRepositoryPort;
import com.bup.account.domain.model.Product;
import com.bup.account.domain.model.ProductStatus;
import com.bup.account.infrastructure.mapper.ProductPersistenceMapper;
import com.bup.account.infrastructure.persistence.entity.ProductEntity;
import com.bup.account.infrastructure.persistence.repository.SpringDataProductRepository;
import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.UUID;


@Repository
@RequiredArgsConstructor
public class JpaProductRepositoryAdapter implements ProductRepositoryPort {

    private final SpringDataProductRepository repository;

    private final ProductPersistenceMapper mapper;

    private final EntityManager entityManager;

    @Override
    public Product create(Product product) {
        ProductEntity entity = mapper.toEntity(product);
        // Ver la nota de JpaAccountRepositoryAdapter: el flush explicito puebla los timestamps.
        entity = repository.saveAndFlush(entity);
        return mapper.toDomain(entity);
    }

    @Override
    public Product update(Product product) {
        ProductEntity entity = mapper.toEntity(product);
        entity = repository.save(entity);
        return mapper.toDomain(entity);
    }

    @Override
    public Optional<Product> findById(UUID productId) {
        return repository.findById(productId).map(mapper::toDomain);
    }

    @Override
    public Optional<Product> findByCip(String cip) {
        return repository.findByCip(cip).map(mapper::toDomain);
    }

    @Override
    public Optional<Product> findByCardNumber(String cardNumber) {
        return repository.findByCardNumber(cardNumber).map(mapper::toDomain);
    }

    @Override
    public List<Product> findByUserId(UUID userId) {
        return mapper.toDomainList(repository.findByAccount_UserId(userId));
    }

    @Override
    public List<UUID> findIdsByUserId(UUID userId) {
        return repository.findIdsByUserId(userId);
    }

    @Override
    public Optional<Product> findByCipAndAccountNumber(String cip, String accountNumber) {
        return repository.findByCipAndCardNumber(cip, accountNumber).map(mapper::toDomain);
    }

    @Override
    public Optional<Product> findByUserIdAndAccountNumber(UUID userId, String accountNumber) {
        return repository.findByAccount_UserIdAndCardNumber(userId, accountNumber).map(mapper::toDomain);
    }

    @Override
    public long countActiveByAccountId(UUID accountId) {
        return repository.countByAccount_IdAndStatus(accountId, ProductStatus.ACTIVE);
    }

    @Override
    public Optional<Product> findByIdForUpdate(UUID productId) {
        return repository.findByIdForUpdate(productId).map(entity -> {
            entityManager.refresh(entity);
            return mapper.toDomain(entity);
        });
    }

    @Override
    public int debit(UUID productId, BigDecimal amount) {
        return repository.debit(productId, amount);
    }

    @Override
    public int credit(UUID productId, BigDecimal amount) {
        return repository.credit(productId, amount);
    }
}
