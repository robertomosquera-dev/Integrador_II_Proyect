package com.bup.account.application.service;

import com.bup.account.application.dto.CreditProductRequest;
import com.bup.account.application.dto.ProductResponse;
import com.bup.account.application.dto.TransferCompletedEvent;
import com.bup.account.application.dto.TransferRequest;
import com.bup.account.application.dto.TransferResponse;
import com.bup.account.application.exception.TransferRejectionException;
import com.bup.account.application.mapper.ProductDtoMapper;
import com.bup.account.application.port.in.CreditProductUseCase;
import com.bup.account.application.port.in.TransferMoneyUseCase;
import com.bup.account.application.port.out.CurrentUserPort;
import com.bup.account.application.port.out.ProductMovementRepositoryPort;
import com.bup.account.application.port.out.ProductRepositoryPort;
import com.bup.account.application.port.out.TransferEventPublisherPort;
import com.bup.account.application.port.out.TransferExecutionPort;
import com.bup.account.domain.model.MovementDirection;
import com.bup.account.domain.model.Product;
import com.bup.account.domain.model.ProductMovement;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class TransferService implements TransferMoneyUseCase, CreditProductUseCase {

    private static final String OPERATION_TYPE = "TRANSFER";

    private static final String SANDBOX_OPERATION_TYPE = "SANDBOX_CREDIT";

    private final ProductRepositoryPort productRepositoryPort;

    private final ProductMovementRepositoryPort productMovementRepositoryPort;

    private final TransferEventPublisherPort transferEventPublisherPort;

    private final CurrentUserPort currentUserPort;

    private final ProductDtoMapper productDtoMapper;
    private final TransferExecutionPort transferExecutionPort;

    /**
     * Todo ocurre en una unica transaccion: debito, credito y los dos movimientos se confirman
     * juntos o no se aplica ninguno.
     */
    @Override
    @Transactional
    public TransferResponse transfer(String idempotencyKey, TransferRequest request) {

        if (idempotencyKey == null || idempotencyKey.isBlank() || idempotencyKey.length() > 64) {
            throw new IllegalArgumentException("Idempotency-Key must contain 1 to 64 characters");
        }

        BigDecimal amount = request.amount();
        if (amount == null || amount.signum() <= 0) {
            throw new TransferRejectionException("INVALID_AMOUNT", "Amount must be greater than zero");
        }
        if (amount.scale() > 4 || (long) amount.precision() - amount.scale() > 15) {
            throw new TransferRejectionException("INVALID_AMOUNT",
                    "Amount must have at most 15 integer digits and 4 decimal places");
        }
        var prior = transferExecutionPort.reserveOrFind(idempotencyKey, currentUserPort.getCurrentUserId(), request);
        if (prior.isPresent()) {
            return TransferResponse.builder().message("Transferencia completada")
                    .operationId(prior.get()).build();
        }

        Product sourceById = productRepositoryPort.findByUserIdAndAccountNumber(
                        currentUserPort.getCurrentUserId(), request.productAccountNumber())
                .orElseThrow(() -> new TransferRejectionException("INVALID_ACCOUNT",
                        "Source product not found for current user"));

        UUID sourceId = sourceById.getId();

        Product destinationByCip = productRepositoryPort.findByCipAndAccountNumber(
                        request.destinationCip(), request.destinationAccountNumber())
                .orElseThrow(() -> new TransferRejectionException("INVALID_ACCOUNT",
                        "Destination product not found for CIP and account number"));

        UUID destinationId = destinationByCip.getId();

        if (sourceId.equals(destinationId)) {
            throw new TransferRejectionException("INVALID_ACCOUNT", "Source and destination products must be different");
        }

        // Se bloquean ambas filas antes de tocarlas, siempre en el mismo orden por id: dos
        // transferencias cruzadas concurrentes se serializan en lugar de interbloquearse.
        lockBothInStableOrder(sourceId, destinationId);

        Product source = productRepositoryPort.findById(sourceId)
                .orElse(sourceById);
        Product destination = productRepositoryPort.findById(destinationId)
                .orElseThrow(() -> new TransferRejectionException("INVALID_ACCOUNT",
                        "Destination product not found: " + destinationId));

        if (!"PEN".equals(source.getCurrency()) || !source.getCurrency().equals(destination.getCurrency())) {
            throw new TransferRejectionException("INVALID_ACCOUNT", "Source and destination must use PEN");
        }

        if (source.getStatus() != com.bup.account.domain.model.ProductStatus.ACTIVE
                || source.getAccount().getStatus() != com.bup.account.domain.model.AccountStatus.ACTIVE) {
            throw new TransferRejectionException("ACCOUNT_BLOCKED", "Source account or product is not active");
        }
        if (destination.getStatus() != com.bup.account.domain.model.ProductStatus.ACTIVE
                || destination.getAccount().getStatus() != com.bup.account.domain.model.AccountStatus.ACTIVE) {
            throw new TransferRejectionException("ACCOUNT_BLOCKED", "Destination account or product is not active");
        }
        if (source.getBalance().compareTo(amount) < 0) {
            throw new TransferRejectionException("INSUFFICIENT_FUNDS", "Insufficient funds");
        }

        // El UPDATE lleva el saldo y el estado en el WHERE, asi que un 0 significa que el motor
        // rechazo la operacion: sin fondos o producto no activo.
        if (productRepositoryPort.debit(sourceId, amount) != 1) {
            throw new TransferRejectionException("ACCOUNT_BLOCKED", "Source balance or status changed during transfer");
        }
        if (productRepositoryPort.credit(destinationId, amount) != 1) {
            throw new TransferRejectionException("ACCOUNT_BLOCKED", "Destination status changed during transfer");
        }

        UUID operationId = UUID.randomUUID();

        recordMovement(operationId, sourceId, MovementDirection.DEBIT, amount,
                destination.getCip(), OPERATION_TYPE, request.description());

        recordMovement(operationId, destinationId, MovementDirection.CREDIT, amount,
                source.getCip(), OPERATION_TYPE, request.description());

        transferExecutionPort.complete(idempotencyKey, operationId);

        // Solo se anuncia una transferencia que ya se aplico: si algo fallo antes, aqui no se llega.
        transferEventPublisherPort.publishTransferCompleted(TransferCompletedEvent.builder()
                .email(currentUserPort.getCurrentUserEmail())
                .userName(source.getAccount().getOwnerFullName())
                .amount(amount)
                .currency(source.getCurrency())
                .date(LocalDateTime.now())
                .source(source.getCip())
                .destination(destination.getCip())
                .eventId(UUID.randomUUID())
                .eventType("TRANSFER_COMPLETED")
                .eventVersion(2)
                .operationId(operationId)
                .userId(currentUserPort.getCurrentUserId())
                .occurredAt(java.time.Instant.now())
                .correlationId(operationId)
                .build());

        return TransferResponse.builder()
                .message("Transferencia completada")
                .operationId(operationId)
                .build();
    }

    /** Compatibility for existing direct service callers; HTTP callers provide a stable key. */
    @Transactional
    public TransferResponse transfer(TransferRequest request) {
        return transfer(UUID.randomUUID().toString(), request);
    }

    /**
     * Abono de sandbox: mismo camino que la pata de credito de una transferencia (UPDATE atomico
     * mas movimiento), pero sin producto de origen. Por eso el movimiento queda sin
     * contrapartida y con su propio {@code operationType}, para no confundirlo con una
     * transferencia real al leer el libro.
     */
    @Override
    @Transactional
    public ProductResponse creditProduct(UUID productId, CreditProductRequest request) {

        BigDecimal amount = request.amount();
        if (amount == null || amount.signum() <= 0) {
            throw new IllegalArgumentException("Amount must be greater than zero");
        }

        productRepositoryPort.findByIdForUpdate(productId);

        productRepositoryPort.findById(productId)
                .orElseThrow(() -> new IllegalArgumentException("Product not found: " + productId));

        if (productRepositoryPort.credit(productId, amount) != 1) {
            throw new IllegalStateException("Product is not active: " + productId);
        }

        recordMovement(UUID.randomUUID(), productId, MovementDirection.CREDIT, amount, null,
                SANDBOX_OPERATION_TYPE, null);

        return productDtoMapper.toResponse(productRepositoryPort.findById(productId).orElseThrow());
    }

    private void lockBothInStableOrder(UUID sourceId, UUID destinationId) {
        List<UUID> ordered = List.of(sourceId, destinationId).stream()
                .sorted(Comparator.naturalOrder())
                .toList();
        ordered.forEach(productRepositoryPort::findByIdForUpdate);
    }

    /**
     * Ambos movimientos comparten {@code operationId}, que es lo que permite relacionarlos como
     * las dos patas de la misma transferencia. El saldo resultante se relee tras el UPDATE.
     */
    private void recordMovement(UUID operationId,
                                UUID productId,
                                MovementDirection direction,
                                BigDecimal amount,
                                String counterpartyCip,
                                String operationType,
                                String description) {

        Product product = productRepositoryPort.findById(productId)
                .orElseThrow(() -> new IllegalStateException("Product vanished mid-transfer: " + productId));

        productMovementRepositoryPort.create(ProductMovement.builder()
                .product(product)
                .operationId(operationId)
                .operationType(operationType)
                .direction(direction)
                .amount(amount)
                .balanceAfter(product.getBalance())
                .counterpartyCip(counterpartyCip)
                .description(description)
                .build());
    }
}
