package com.bup.account.application.service;

import com.bup.account.application.dto.AccountResponse;
import com.bup.account.application.dto.AccountSummaryResponse;
import com.bup.account.application.dto.AccountStatusChangedEvent;
import com.bup.account.application.dto.ProvisionAccountRequest;
import com.bup.account.application.dto.ProductResponse;
import com.bup.account.application.dto.StatusChangeResponse;
import com.bup.account.application.dto.UpdateAccountStatusRequest;
import com.bup.account.application.mapper.AccountDtoMapper;
import com.bup.account.application.mapper.ProductDtoMapper;
import com.bup.account.application.port.in.ChangeAccountStatusUseCase;
import com.bup.account.application.port.in.CreateAccountUseCase;
import com.bup.account.application.port.in.CreateProductUseCase;
import com.bup.account.application.port.in.GetAccountByUserUseCase;
import com.bup.account.application.port.in.GetAccountSummaryUseCase;
import com.bup.account.application.port.in.ProvisionAccountUseCase;
import com.bup.account.application.port.out.AccountEventPublisherPort;
import com.bup.account.application.port.out.AccountRepositoryPort;
import com.bup.account.application.port.out.AccountStatusHistoryRepositoryPort;
import com.bup.account.application.port.out.CurrentUserPort;
import com.bup.account.application.port.out.ProductRepositoryPort;
import com.bup.account.domain.model.Account;
import com.bup.account.domain.model.AccountStatus;
import com.bup.account.domain.model.AccountStatusHistory;
import com.bup.account.domain.model.Product;
import com.bup.account.domain.model.ProductStatus;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.math.BigDecimal;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;


@Service
@RequiredArgsConstructor
public class AccountService implements CreateAccountUseCase, ChangeAccountStatusUseCase,
        GetAccountByUserUseCase, GetAccountSummaryUseCase, ProvisionAccountUseCase {

    private static final String CREATION_REASON = "Creacion de la cuenta";

    private final AccountRepositoryPort accountRepositoryPort;

    private final AccountStatusHistoryRepositoryPort accountStatusHistoryRepositoryPort;

    private final AccountEventPublisherPort accountEventPublisherPort;

    private final CreateProductUseCase createProductUseCase;

    private final CurrentUserPort currentUserPort;

    private final AccountDtoMapper accountDtoMapper;

    private final ProductRepositoryPort productRepositoryPort;

    private final ProductDtoMapper productDtoMapper;

    @Override
    @Transactional(readOnly = true)
    public AccountSummaryResponse getSummary() {
        UUID userId = currentUserPort.getCurrentUserId();

        Account account = accountRepositoryPort.findByUserId(userId)
                .orElseThrow(() -> new IllegalArgumentException("Account not found for user: " + userId));

        List<Product> products = productRepositoryPort.findByUserId(userId);

        BigDecimal totalBalance = products.stream().map(Product::getBalance)
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        long activeCount = products.stream().filter(product -> product.getStatus() == ProductStatus.ACTIVE).count();
        
        return new AccountSummaryResponse(account.getId(), account.getStatus(), "PEN", totalBalance,
                products.size(), activeCount);
    }

    @Override
    @Transactional(readOnly = true)
    public AccountResponse getAccountByUserId(UUID userId) {
        Account account = accountRepositoryPort.findByUserId(userId)
                .orElseThrow(() -> new IllegalArgumentException("Account not found for user: " + userId));
        AccountResponse response = accountDtoMapper.toResponse(account);

        return AccountResponse.builder()
                .id(response.id())
                .userId(response.userId())
                .status(response.status())
                .products(productDtoMapper.toResponseList(productRepositoryPort.findByUserId(userId)))
                .openedAt(response.openedAt())
                .closedAt(response.closedAt())
                .createdAt(response.createdAt())
                .updatedAt(response.updatedAt())
                .build();
    }

    /**
     * Crea la Account del usuario actual y, en la misma transaccion, su primer registro de
     * historial y su producto inicial SAVINGS. El cliente no envia nada.
     */
    @Override
    @Transactional
    public AccountResponse createAccount() {

        //Extrayendo del token userId y email
        UUID currentUserId = currentUserPort.getCurrentUserId();
        String currentUserEmail = currentUserPort.getCurrentUserEmail();
        String ownerFullName = currentUserPort.getCurrentUserFullName();

        accountRepositoryPort.lockUser(currentUserId);
        return createAccount(currentUserId, currentUserEmail, ownerFullName);
    }

    @Override
    @Transactional
    public AccountResponse provisionAccount(UUID userId, ProvisionAccountRequest request) {
        accountRepositoryPort.lockUser(userId);
        if (accountRepositoryPort.findByUserId(userId).isPresent()) return getAccountByUserId(userId);
        return createAccount(userId, request.email(), request.ownerFullName());
    }

    private AccountResponse createAccount(UUID currentUserId, String currentUserEmail, String ownerFullName) {
        //Creamos una instacia de cuenta con los datos del usuario
        Account account = Account.builder()
                .userId(currentUserId)
                .ownerFullName(ownerFullName)
                .build();

        //La activamos
        account.open();

        //Guardamos la cuenta en la base de datos
        account = accountRepositoryPort.create(account);

        //Grabamos el historia de estado
        recordStatusChange(account, null, AccountStatus.ACTIVE, CREATION_REASON, currentUserId);

        //Notificamos el cambio de estado de la cuenta
        publishStatusChanged(account, currentUserEmail, null, AccountStatus.ACTIVE, CREATION_REASON);

        //Creamos el producto inicial (Por ahora esta definido como cuenta de ahorro)
        ProductResponse initialProduct = createProductUseCase.createInitialProduct(currentUserId);

        //Mapeamos el objecto de dominio a dto
        AccountResponse response = accountDtoMapper.toResponse(account);

        //Devolvemos la respuesta
        return AccountResponse.builder()
                .id(response.id())
                .userId(response.userId())
                .status(response.status())
                .products(List.of(initialProduct))
                .openedAt(response.openedAt())
                .closedAt(response.closedAt())
                .createdAt(response.createdAt())
                .updatedAt(response.updatedAt())
                .build();
    }

    /**
     * El propietario solo puede pausar y reactivar voluntariamente su cuenta.
     */
    @Override
    @Transactional
    public StatusChangeResponse changeStatusInactiveByUser(UUID accountId, UpdateAccountStatusRequest request) {

        UUID currentUserId = currentUserPort.getCurrentUserId();
        String currentUserEmail = currentUserPort.getCurrentUserEmail();
        Account account = findOwnedAccount(accountId, currentUserId);

        AccountStatus previousStatus = account.getStatus();
        if ((previousStatus != AccountStatus.ACTIVE && previousStatus != AccountStatus.INACTIVE)
                || (request.status() != AccountStatus.ACTIVE && request.status() != AccountStatus.INACTIVE)) {
            throw new IllegalStateException("Owner cannot change account status: "
                    + previousStatus + " -> " + request.status());
        }

        account.changeStatus(request.status());
        account = accountRepositoryPort.update(account);

        recordStatusChange(account, previousStatus, request.status(), request.reason(), currentUserId);
        publishStatusChanged(account, currentUserEmail, previousStatus, request.status(), request.reason());

        return StatusChangeResponse.builder()
                .message("Estado de la cuenta actualizado a " + request.status())
                .build();
    }

    @Override
    @Transactional
    public StatusChangeResponse changeStatusByAdmin(UUID userId, UUID accountId, String email,
                                                    UpdateAccountStatusRequest request) {
        UUID currentAdminId = currentUserPort.getCurrentUserId();

        Account account = findOwnedAccount(accountId, userId);

        account.getStatus().validateTransitionTo(request.status());

        if (request.status() == AccountStatus.CLOSED) {
            // El alta de productos toma primero la fila de Account. Al bloquear después los
            // productos, el cierre espera las transferencias en curso antes de leer sus saldos.
            account = accountRepositoryPort.findByUserIdForUpdate(userId)
                    .filter(locked -> accountId.equals(locked.getId()))
                    .orElseThrow(() -> new IllegalStateException("Account changed during closure"));
            productRepositoryPort.findIdsByUserId(userId).stream()
                    .sorted(Comparator.naturalOrder())
                    .forEach(productId -> {
                        Product locked = productRepositoryPort.findByIdForUpdate(productId)
                                .orElseThrow(() -> new IllegalStateException("Product changed during closure"));
                        if (locked.getBalance() == null || locked.getBalance().signum() != 0) {
                            throw new IllegalStateException("Account with product balance cannot be closed");
                        }
                    });
        }

        AccountStatus previousStatus = account.getStatus();

        account.changeStatus(request.status());

        account = accountRepositoryPort.update(account);

        recordStatusChange(account, previousStatus, request.status(), request.reason(), currentAdminId);

        publishStatusChanged(account, null, previousStatus, request.status(), request.reason());

        return StatusChangeResponse.builder()
                .message("Estado de la cuenta actualizado a " + request.status())
                .build();
    }

    /**
     * Publica el contrato tal y como lo espera Notification Service: los estados van como texto
     * y {@code previousStatus} viaja nulo en la apertura de la cuenta.
     */
    private void publishStatusChanged(Account account, String email,
                                      AccountStatus previousStatus,
                                      AccountStatus newStatus,
                                      String reason) {

        accountEventPublisherPort.publishStatusChanged(AccountStatusChangedEvent.builder()
                .email(email)
                .userName(account.getOwnerFullName())
                .previousStatus(previousStatus == null ? null : previousStatus.name())
                .newStatus(newStatus.name())
                .date(LocalDateTime.now())
                .reason(reason)
                .eventId(UUID.randomUUID())
                .eventType("ACCOUNT_STATUS_CHANGED")
                .eventVersion(2)
                .accountId(account.getId())
                .userId(account.getUserId())
                .occurredAt(java.time.Instant.now())
                .correlationId(account.getId())
                .build());
    }

    private void recordStatusChange(Account account,
                                    AccountStatus previousStatus,
                                    AccountStatus newStatus,
                                    String reason,
                                    UUID changedBy) {

        accountStatusHistoryRepositoryPort.create(AccountStatusHistory.builder()
                .account(account)
                .previousStatus(previousStatus)
                .newStatus(newStatus)
                .reason(reason)
                .changedBy(changedBy)
                .build());
    }

    /**
     * Conocer el accountId no basta: la Account debe ser la del usuario actual.
     */
    private Account findOwnedAccount(UUID accountId, UUID currentUserId) {

        Account account = accountRepositoryPort.findById(accountId)
                .orElseThrow(() -> new IllegalArgumentException("Account not found: " + accountId));

        if (!currentUserId.equals(account.getUserId())) {
            throw new IllegalStateException("Account does not belong to the current user");
        }

        return account;
    }

}
