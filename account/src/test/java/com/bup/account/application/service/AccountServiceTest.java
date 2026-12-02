package com.bup.account.application.service;

import com.bup.account.application.dto.AccountResponse;
import com.bup.account.application.dto.AccountStatusChangedEvent;
import com.bup.account.application.dto.CreateProductRequest;
import com.bup.account.application.dto.ProductResponse;
import com.bup.account.application.dto.StatusChangeResponse;
import com.bup.account.application.dto.UpdateAccountStatusRequest;
import com.bup.account.application.mapper.AccountDtoMapper;
import com.bup.account.application.mapper.ProductDtoMapper;
import com.bup.account.application.port.in.CreateProductUseCase;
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
import com.bup.account.domain.model.ProductType;
import com.bup.account.infrastructure.client.UserClient;
import com.bup.account.support.data.AccountTestData;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mapstruct.factory.Mappers;
import org.mockito.ArgumentCaptor;
import org.mockito.Captor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AccountServiceTest {

    @Test
    void resumen_de_usuario_sin_cuenta_conserva_error_de_recurso_inexistente() {
        when(currentUserPort.getCurrentUserId()).thenReturn(currentUserId);
        when(accountRepositoryPort.findByUserId(currentUserId)).thenReturn(Optional.empty());

        org.assertj.core.api.Assertions.assertThatThrownBy(() -> service.getSummary())
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Account not found for user: " + currentUserId);
        org.mockito.Mockito.verifyNoInteractions(productRepositoryPort);
    }

    @Mock
    private AccountRepositoryPort accountRepositoryPort;

    @Mock
    private AccountStatusHistoryRepositoryPort accountStatusHistoryRepositoryPort;

    @Mock
    private AccountEventPublisherPort accountEventPublisherPort;

    @Mock
    private CreateProductUseCase createProductUseCase;

    @Mock
    private CurrentUserPort currentUserPort;

    @Mock
    private UserClient userClient;

    @Mock
    private ProductRepositoryPort productRepositoryPort;

    @Captor
    private ArgumentCaptor<Account> accountCaptor;

    @Captor
    private ArgumentCaptor<CreateProductRequest> productRequestCaptor;

    @Captor
    private ArgumentCaptor<AccountStatusHistory> historyCaptor;

    @Captor
    private ArgumentCaptor<AccountStatusChangedEvent> eventCaptor;

    private AccountService service;

    private final UUID currentUserId = UUID.randomUUID();

    private static final String EMAIL = "titular@bup.test";

    @BeforeEach
    void setUp() {
        service = new AccountService(accountRepositoryPort, accountStatusHistoryRepositoryPort,
                accountEventPublisherPort, createProductUseCase, currentUserPort,
                userClient,
                Mappers.getMapper(AccountDtoMapper.class), productRepositoryPort,
                Mappers.getMapper(ProductDtoMapper.class));
    }

    @Test
    void administrador_consulta_cuenta_y_todos_sus_productos() {
        UUID ownerId = UUID.randomUUID();
        UUID accountId = UUID.randomUUID();
        Account account = Account.builder().id(accountId).userId(ownerId)
                .status(AccountStatus.SUSPENDED).build();
        when(accountRepositoryPort.findByUserId(ownerId)).thenReturn(Optional.of(account));
        when(productRepositoryPort.findByUserId(ownerId)).thenReturn(List.of(
                Product.builder().id(UUID.randomUUID()).account(account).type(ProductType.SAVINGS)
                        .status(ProductStatus.ACTIVE).alias("Ahorros").build(),
                Product.builder().id(UUID.randomUUID()).account(account).type(ProductType.CHECKING)
                        .status(ProductStatus.INACTIVE).alias("Corriente").build()));

        AccountResponse response = service.getAccountByUserId(ownerId);

        assertThat(response.id()).isEqualTo(accountId);
        assertThat(response.userId()).isEqualTo(ownerId);
        assertThat(response.status()).isEqualTo(AccountStatus.SUSPENDED);
        assertThat(response.products()).extracting(ProductResponse::alias)
                .containsExactly("Ahorros", "Corriente");
        assertThat(response.products()).extracting(ProductResponse::status)
                .containsExactly(ProductStatus.ACTIVE, ProductStatus.INACTIVE);
    }

    @Test
    void cuenta_inexistente_no_consulta_productos() {
        UUID ownerId = UUID.randomUUID();
        when(accountRepositoryPort.findByUserId(ownerId)).thenReturn(Optional.empty());

        org.assertj.core.api.Assertions.assertThatThrownBy(() -> service.getAccountByUserId(ownerId))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Account not found for user");
        org.mockito.Mockito.verifyNoInteractions(productRepositoryPort);
    }

    private void portsEchoBack() {
        when(currentUserPort.getCurrentUserId()).thenReturn(currentUserId);
        when(currentUserPort.getCurrentUserEmail()).thenReturn(EMAIL);
        when(currentUserPort.getCurrentUserFullName()).thenReturn("Ana Torres");
        when(accountRepositoryPort.create(any(Account.class))).thenAnswer(call -> call.getArgument(0));
        when(createProductUseCase.createProduct(any(CreateProductRequest.class)))
                .thenReturn(ProductResponse.builder()
                        .id(UUID.randomUUID())
                        .type(ProductType.SAVINGS)
                        .alias("Cuenta bancaria")
                        .balance(BigDecimal.ZERO)
                        .currency("PEN")
                        .build());
    }

    @Test
    void crea_la_cuenta_del_usuario_del_contexto_y_la_deja_activa() {
        portsEchoBack();

        service.createAccount();

        verify(accountRepositoryPort).create(accountCaptor.capture());
        Account saved = accountCaptor.getValue();

        assertThat(saved.getUserId()).isEqualTo(currentUserId);
        assertThat(saved.getOwnerFullName()).isEqualTo("Ana Torres");
        assertThat(saved.getStatus()).isEqualTo(AccountStatus.ACTIVE);
        assertThat(saved.getOpenedAt()).isNotNull();
    }

    @Test
    void crea_automaticamente_el_producto_inicial_savings() {
        portsEchoBack();

        service.createAccount();

        verify(createProductUseCase).createProduct(productRequestCaptor.capture());
        CreateProductRequest initial = productRequestCaptor.getValue();

        assertThat(initial.type()).isEqualTo(ProductType.SAVINGS);
        assertThat(initial.alias()).isEqualTo("Cuenta bancaria");
    }

    @Test
    void devuelve_la_cuenta_con_su_producto_inicial() {
        portsEchoBack();

        AccountResponse response = service.createAccount();

        assertThat(response.userId()).isEqualTo(currentUserId);
        assertThat(response.status()).isEqualTo(AccountStatus.ACTIVE);
        assertThat(response.products()).hasSize(1);
        assertThat(response.products().getFirst().type()).isEqualTo(ProductType.SAVINGS);
        assertThat(response.products().getFirst().alias()).isEqualTo("Cuenta bancaria");
        assertThat(response.products().getFirst().balance()).isEqualByComparingTo(BigDecimal.ZERO);
        assertThat(response.products().getFirst().currency()).isEqualTo("PEN");
    }

    @Test
    void la_creacion_registra_el_historial_inicial_null_a_active() {
        portsEchoBack();

        service.createAccount();

        verify(accountStatusHistoryRepositoryPort).create(historyCaptor.capture());
        AccountStatusHistory initial = historyCaptor.getValue();

        assertThat(initial.getPreviousStatus()).isNull();
        assertThat(initial.getNewStatus()).isEqualTo(AccountStatus.ACTIVE);
        assertThat(initial.getChangedBy()).isEqualTo(currentUserId);
        assertThat(initial.getReason()).isEqualTo("Creacion de la cuenta");
    }

    private UUID accountWithStatus(AccountStatus status) {
        UUID accountId = UUID.randomUUID();
        when(currentUserPort.getCurrentUserId()).thenReturn(currentUserId);
        when(currentUserPort.getCurrentUserEmail()).thenReturn(EMAIL);
        when(accountRepositoryPort.findById(accountId)).thenReturn(java.util.Optional.of(
                AccountTestData.activeAccount().id(accountId).userId(currentUserId).status(status).build()));
        return accountId;
    }

    private UpdateAccountStatusRequest statusRequest(AccountStatus status) {
        return UpdateAccountStatusRequest.builder().status(status).reason("Motivo").build();
    }

    @org.junit.jupiter.params.ParameterizedTest(name = "{0} -> {1}")
    @org.junit.jupiter.params.provider.CsvSource({
            "ACTIVE,   INACTIVE",
            "INACTIVE, ACTIVE"
    })
    void aplica_las_transiciones_validas_y_registra_el_historial(AccountStatus from, AccountStatus to) {
        UUID accountId = accountWithStatus(from);
        when(accountRepositoryPort.update(any(Account.class))).thenAnswer(call -> call.getArgument(0));

        StatusChangeResponse response = service.changeStatusInactiveByUser(accountId, statusRequest(to));

        assertThat(response.message()).contains(to.name());

        verify(accountRepositoryPort).update(accountCaptor.capture());
        assertThat(accountCaptor.getValue().getStatus()).isEqualTo(to);

        verify(accountStatusHistoryRepositoryPort).create(historyCaptor.capture());
        AccountStatusHistory history = historyCaptor.getValue();
        assertThat(history.getPreviousStatus()).isEqualTo(from);
        assertThat(history.getNewStatus()).isEqualTo(to);
        assertThat(history.getReason()).isEqualTo("Motivo");
        assertThat(history.getChangedBy()).isEqualTo(currentUserId);
    }

    @org.junit.jupiter.params.ParameterizedTest(name = "{0} -> {1} se rechaza")
    @org.junit.jupiter.params.provider.CsvSource({
            "CLOSED,   ACTIVE",
            "CLOSED,   INACTIVE",
            "SUSPENDED, ACTIVE",
            "SUSPENDED, INACTIVE",
            "ACTIVE, SUSPENDED",
            "INACTIVE, SUSPENDED",
            "ACTIVE, CLOSED",
            "INACTIVE, CLOSED",
            "ACTIVE,   ACTIVE",
            "INACTIVE, INACTIVE"
    })
    void rechaza_las_transiciones_invalidas_sin_tocar_nada(AccountStatus from, AccountStatus to) {
        UUID accountId = accountWithStatus(from);

        org.assertj.core.api.Assertions.assertThatThrownBy(
                        () -> service.changeStatusInactiveByUser(accountId, statusRequest(to)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("account status");

        verify(accountRepositoryPort, org.mockito.Mockito.never()).update(any());
        verify(accountStatusHistoryRepositoryPort, org.mockito.Mockito.never()).create(any());
        verify(accountEventPublisherPort, org.mockito.Mockito.never()).publishStatusChanged(any());
    }

    @Test
    void rechaza_cambiar_el_estado_de_una_cuenta_de_otro_usuario() {
        UUID accountId = UUID.randomUUID();
        when(currentUserPort.getCurrentUserId()).thenReturn(currentUserId);
        when(accountRepositoryPort.findById(accountId)).thenReturn(java.util.Optional.of(
                Account.builder().id(accountId).userId(UUID.randomUUID()).status(AccountStatus.ACTIVE).build()));

        org.assertj.core.api.Assertions.assertThatThrownBy(
                        () -> service.changeStatusInactiveByUser(accountId, statusRequest(AccountStatus.INACTIVE)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("Account does not belong to the current user");

        verify(accountRepositoryPort, org.mockito.Mockito.never()).update(any());
        verify(accountStatusHistoryRepositoryPort, org.mockito.Mockito.never()).create(any());
    }

    @Test
    void rechaza_cambiar_el_estado_de_una_cuenta_inexistente() {
        UUID accountId = UUID.randomUUID();
        when(currentUserPort.getCurrentUserId()).thenReturn(currentUserId);
        when(accountRepositoryPort.findById(accountId)).thenReturn(java.util.Optional.empty());

        org.assertj.core.api.Assertions.assertThatThrownBy(
                        () -> service.changeStatusInactiveByUser(accountId, statusRequest(AccountStatus.INACTIVE)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Account not found");
    }

    @Test
    void la_creacion_publica_el_evento_con_el_email_y_sin_estado_anterior() {
        portsEchoBack();

        service.createAccount();

        verify(accountEventPublisherPort).publishStatusChanged(eventCaptor.capture());
        AccountStatusChangedEvent event = eventCaptor.getValue();

        assertThat(event.email()).isEqualTo(EMAIL);
        assertThat(event.previousStatus()).isNull();
        assertThat(event.newStatus()).isEqualTo("ACTIVE");
        assertThat(event.reason()).isEqualTo("Creacion de la cuenta");
        assertThat(event.date()).isNotNull();
    }

    @org.junit.jupiter.params.ParameterizedTest(name = "{0} -> {1} publica el evento")
    @org.junit.jupiter.params.provider.CsvSource({
            "ACTIVE,   INACTIVE",
            "INACTIVE, ACTIVE"
    })
    void el_cambio_de_estado_publica_el_evento_con_el_contrato_completo(AccountStatus from, AccountStatus to) {
        UUID accountId = accountWithStatus(from);
        when(accountRepositoryPort.update(any(Account.class))).thenAnswer(call -> call.getArgument(0));

        service.changeStatusInactiveByUser(accountId, statusRequest(to));

        verify(accountEventPublisherPort).publishStatusChanged(eventCaptor.capture());
        AccountStatusChangedEvent event = eventCaptor.getValue();

        // El email sale del contexto, nunca del DTO de entrada.
        assertThat(event.email()).isEqualTo(EMAIL);
        assertThat(event.previousStatus()).isEqualTo(from.name());
        assertThat(event.newStatus()).isEqualTo(to.name());
        assertThat(event.reason()).isEqualTo("Motivo");
        assertThat(event.date()).isNotNull();
    }

    @Test
    void una_transicion_invalida_no_publica_ningun_evento() {
        UUID accountId = accountWithStatus(AccountStatus.CLOSED);

        org.assertj.core.api.Assertions.assertThatThrownBy(
                        () -> service.changeStatusInactiveByUser(accountId, statusRequest(AccountStatus.ACTIVE)))
                .isInstanceOf(IllegalStateException.class);

        verify(accountEventPublisherPort, org.mockito.Mockito.never()).publishStatusChanged(any());
    }

    @org.junit.jupiter.params.ParameterizedTest(name = "admin {0} -> {1}")
    @org.junit.jupiter.params.provider.CsvSource({
            "ACTIVE, SUSPENDED",
            "INACTIVE, SUSPENDED",
            "SUSPENDED, ACTIVE",
            "SUSPENDED, INACTIVE"
    })
    void administrador_suspende_y_levanta_suspension(AccountStatus from, AccountStatus to) {
        UUID ownerId = UUID.randomUUID();
        UUID accountId = UUID.randomUUID();
        when(currentUserPort.getCurrentUserId()).thenReturn(currentUserId);
        when(accountRepositoryPort.findById(accountId)).thenReturn(java.util.Optional.of(
                Account.builder().id(accountId).userId(ownerId).status(from).build()));
        when(accountRepositoryPort.update(any(Account.class))).thenAnswer(call -> call.getArgument(0));

        service.changeStatusByAdmin(ownerId, accountId, EMAIL, statusRequest(to));

        verify(accountRepositoryPort).update(accountCaptor.capture());
        assertThat(accountCaptor.getValue().getStatus()).isEqualTo(to);
        verify(accountStatusHistoryRepositoryPort).create(historyCaptor.capture());
        assertThat(historyCaptor.getValue().getPreviousStatus()).isEqualTo(from);
        assertThat(historyCaptor.getValue().getNewStatus()).isEqualTo(to);
        assertThat(historyCaptor.getValue().getChangedBy()).isEqualTo(currentUserId);
        verify(accountEventPublisherPort).publishStatusChanged(eventCaptor.capture());
        assertThat(eventCaptor.getValue().previousStatus()).isEqualTo(from.name());
        assertThat(eventCaptor.getValue().newStatus()).isEqualTo(to.name());
    }

    @Test
    void administrador_no_reabre_cuenta_cerrada_ni_produce_efectos() {
        UUID accountId = UUID.randomUUID();
        when(currentUserPort.getCurrentUserId()).thenReturn(currentUserId);
        when(accountRepositoryPort.findById(accountId)).thenReturn(java.util.Optional.of(
                Account.builder().id(accountId).userId(currentUserId).status(AccountStatus.CLOSED).build()));

        org.assertj.core.api.Assertions.assertThatThrownBy(
                () -> service.changeStatusByAdmin(currentUserId, accountId, EMAIL,
                        statusRequest(AccountStatus.ACTIVE)))
                .isInstanceOf(IllegalStateException.class);

        verify(accountRepositoryPort, org.mockito.Mockito.never()).update(any());
        verify(accountStatusHistoryRepositoryPort, org.mockito.Mockito.never()).create(any());
        verify(accountEventPublisherPort, org.mockito.Mockito.never()).publishStatusChanged(any());
    }

    @Test
    void administrador_no_cierra_cuenta_con_saldo_en_producto_inactivo() {
        UUID ownerId = UUID.randomUUID();
        UUID accountId = UUID.randomUUID();
        UUID productId = UUID.randomUUID();
        Account account = AccountTestData.activeAccount().id(accountId).userId(ownerId).build();
        Product product = Product.builder().id(productId).account(account)
                .status(ProductStatus.INACTIVE).balance(new BigDecimal("0.01")).build();
        when(currentUserPort.getCurrentUserId()).thenReturn(currentUserId);
        when(accountRepositoryPort.findById(accountId)).thenReturn(Optional.of(account));
        when(accountRepositoryPort.findByUserIdForUpdate(ownerId)).thenReturn(Optional.of(account));
        when(productRepositoryPort.findIdsByUserId(ownerId)).thenReturn(List.of(productId));
        when(productRepositoryPort.findByIdForUpdate(productId)).thenReturn(Optional.of(product));

        org.assertj.core.api.Assertions.assertThatThrownBy(() ->
                service.changeStatusByAdmin(ownerId, accountId, EMAIL, statusRequest(AccountStatus.CLOSED)))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("balance");

        verify(accountRepositoryPort, org.mockito.Mockito.never()).update(any());
        verify(accountStatusHistoryRepositoryPort, org.mockito.Mockito.never()).create(any());
        verify(accountEventPublisherPort, org.mockito.Mockito.never()).publishStatusChanged(any());
    }

    @Test
    void administrador_puede_cerrar_cuenta_con_productos_sin_saldo() {
        UUID ownerId = UUID.randomUUID();
        UUID accountId = UUID.randomUUID();
        UUID productId = UUID.randomUUID();
        Account account = AccountTestData.activeAccount().id(accountId).userId(ownerId).build();
        Product product = Product.builder().id(productId).account(account)
                .status(ProductStatus.ACTIVE).balance(BigDecimal.ZERO).build();
        when(currentUserPort.getCurrentUserId()).thenReturn(currentUserId);
        when(accountRepositoryPort.findById(accountId)).thenReturn(Optional.of(account));
        when(accountRepositoryPort.findByUserIdForUpdate(ownerId)).thenReturn(Optional.of(account));
        when(productRepositoryPort.findIdsByUserId(ownerId)).thenReturn(List.of(productId));
        when(productRepositoryPort.findByIdForUpdate(productId)).thenReturn(Optional.of(product));
        when(accountRepositoryPort.update(any(Account.class))).thenAnswer(call -> call.getArgument(0));

        service.changeStatusByAdmin(ownerId, accountId, EMAIL, statusRequest(AccountStatus.CLOSED));

        verify(accountRepositoryPort).update(accountCaptor.capture());
        assertThat(accountCaptor.getValue().getStatus()).isEqualTo(AccountStatus.CLOSED);
        verify(accountStatusHistoryRepositoryPort).create(any());
        verify(accountEventPublisherPort).publishStatusChanged(any());
    }
}
