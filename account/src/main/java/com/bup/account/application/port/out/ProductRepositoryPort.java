package com.bup.account.application.port.out;

import com.bup.account.domain.model.Product;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ProductRepositoryPort {

    Product create(Product product);

    Product update(Product product);

    Optional<Product> findById(UUID productId);

    Optional<Product> findByCip(String cip);

    Optional<Product> findByCardNumber(String cardNumber);

    List<Product> findByUserId(UUID userId);

    /** Identificadores sin cargar saldos antes de adquirir los bloqueos de cierre. */
    List<UUID> findIdsByUserId(UUID userId);


    Optional<Product> findByCipAndAccountNumber(String cip,String accountNumber);
    Optional<Product> findByUserIdAndAccountNumber(UUID userId,String accountNumber);

    /** Productos ACTIVOS de la Account, para comprobar el limite antes de crear otro. */
    long countActiveByAccountId(UUID accountId);

    /** Lectura con bloqueo pesimista, para serializar movimientos sobre el mismo producto. */
    Optional<Product> findByIdForUpdate(UUID productId);

    /**
     * Resta el importe al producto en una sola sentencia condicionada por saldo y estado.
     *
     * @return 1 si se aplico; 0 si el producto no existe, no esta activo o no tiene fondos.
     */
    int debit(UUID productId, BigDecimal amount);

    /**
     * Suma el importe al producto en una sola sentencia condicionada por estado.
     *
     * @return 1 si se aplico; 0 si el producto no existe o no esta activo.
     */
    int credit(UUID productId, BigDecimal amount);
}
