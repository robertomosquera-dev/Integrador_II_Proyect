package com.bup.account.application.service;

import com.bup.account.application.dto.CreditProductRequest;
import com.bup.account.application.dto.ProductResponse;
import com.bup.account.application.mapper.ProductDtoMapper;
import com.bup.account.application.dto.TransferRequest;
import com.bup.account.application.dto.TransferResponse;
import com.bup.account.application.dto.TransferCompletedEvent;
import com.bup.account.application.port.out.ProductMovementRepositoryPort;
import com.bup.account.application.port.out.CurrentUserPort;
import com.bup.account.application.port.out.TransferEventPublisherPort;
import com.bup.account.application.port.out.ProductRepositoryPort;
import com.bup.account.domain.model.Account;
import com.bup.account.domain.model.ProductMovement;
import com.bup.account.domain.model.MovementDirection;
import com.bup.account.domain.model.Product;
import com.bup.account.domain.model.ProductType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Captor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mapstruct.factory.Mappers;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class TransferServiceTest {

    @Mock
    private ProductRepositoryPort productRepositoryPort;

    @Mock
    private ProductMovementRepositoryPort productMovementRepositoryPort;

    @Mock
    private TransferEventPublisherPort transferEventPublisherPort;

    @Mock
    private CurrentUserPort currentUserPort;

    @Mock
    private com.bup.account.application.port.out.TransferExecutionPort transferExecutionPort;

    @Captor
    private ArgumentCaptor<ProductMovement> movementCaptor;

    @Captor
    private ArgumentCaptor<TransferCompletedEvent> eventCaptor;

    private TransferService service;

    private final UUID sourceId = UUID.randomUUID();
    private final UUID destinationId = UUID.randomUUID();

    private final Account account = Account.builder().id(UUID.randomUUID()).userId(UUID.randomUUID())
            .status(com.bup.account.domain.model.AccountStatus.ACTIVE).build();

    @BeforeEach
    void setUp() {
        service = new TransferService(productRepositoryPort, productMovementRepositoryPort,
                transferEventPublisherPort, currentUserPort, Mappers.getMapper(ProductDtoMapper.class),
                transferExecutionPort);
        org.mockito.Mockito.lenient().when(transferExecutionPort.reserveOrFind(
                org.mockito.ArgumentMatchers.anyString(), org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.any())).thenReturn(java.util.Optional.empty());
    }

    private Product product(UUID id, String cip, BigDecimal balance) {
        return Product.builder()
                .id(id)
                .account(account)
                .type(ProductType.SAVINGS)
                .alias("alias")
                .cip(cip)
                .balance(balance)
                .status(com.bup.account.domain.model.ProductStatus.ACTIVE)
                .build();
    }

    private void bothProductsExist() {
        when(currentUserPort.getCurrentUserId()).thenReturn(account.getUserId());
        when(productRepositoryPort.findByUserIdAndAccountNumber(account.getUserId(), "1111111111111111"))
                .thenReturn(Optional.of(product(sourceId, "11111111111111111111", new BigDecimal("100.0000"))));
        when(productRepositoryPort.findById(sourceId))
                .thenReturn(Optional.of(product(sourceId, "11111111111111111111", new BigDecimal("100.0000"))));
        when(productRepositoryPort.findById(destinationId))
                .thenReturn(Optional.of(product(destinationId, "22222222222222222222", new BigDecimal("50.0000"))));
        when(productRepositoryPort.findByCipAndAccountNumber("22222222222222222222", "2222222222222222"))
                .thenReturn(Optional.of(product(destinationId, "22222222222222222222", new BigDecimal("50.0000"))));
    }

    private TransferRequest request(String amount) {
        return TransferRequest.builder()
                .productAccountNumber("1111111111111111")
                .destinationCip("22222222222222222222")
                .destinationAccountNumber("2222222222222222")
                .amount(new BigDecimal(amount))
                .build();
    }

    @Test
    void mueve_el_dinero_con_el_metodo_atomico_del_repositorio() {
        bothProductsExist();
        when(productRepositoryPort.debit(eq(sourceId), any(BigDecimal.class))).thenReturn(1);
        when(productRepositoryPort.credit(eq(destinationId), any(BigDecimal.class))).thenReturn(1);

        TransferResponse response = service.transfer(request("30.00"));

        verify(productRepositoryPort).debit(sourceId, new BigDecimal("30.00"));
        verify(productRepositoryPort).credit(destinationId, new BigDecimal("30.00"));
        assertThat(response.message()).isEqualTo("Transferencia completada");
    }

    @Test
    void bloquea_ambos_productos_antes_de_moverlos() {
        bothProductsExist();
        when(productRepositoryPort.debit(eq(sourceId), any(BigDecimal.class))).thenReturn(1);
        when(productRepositoryPort.credit(eq(destinationId), any(BigDecimal.class))).thenReturn(1);

        service.transfer(request("10.00"));

        verify(productRepositoryPort).findByIdForUpdate(sourceId);
        verify(productRepositoryPort).findByIdForUpdate(destinationId);
    }

    @Test
    void registra_debito_y_credito_con_el_mismo_operation_id() {
        bothProductsExist();
        when(productRepositoryPort.debit(eq(sourceId), any(BigDecimal.class))).thenReturn(1);
        when(productRepositoryPort.credit(eq(destinationId), any(BigDecimal.class))).thenReturn(1);

        TransferResponse response = service.transfer(request("30.00"));

        verify(productMovementRepositoryPort, org.mockito.Mockito.times(2)).create(movementCaptor.capture());
        List<ProductMovement> movements = movementCaptor.getAllValues();

        assertThat(movements).hasSize(2);
        assertThat(response.operationId()).isNotNull().isEqualTo(movements.getFirst().getOperationId());
        assertThat(movements.get(0).getOperationId()).isEqualTo(movements.get(1).getOperationId());
        assertThat(movements.get(0).getDirection()).isEqualTo(MovementDirection.DEBIT);
        assertThat(movements.get(1).getDirection()).isEqualTo(MovementDirection.CREDIT);
        assertThat(movements.get(0).getOperationType()).isEqualTo("TRANSFER");
        // Cada movimiento apunta a su producto y guarda el numero del contrario.
        assertThat(movements.get(0).getProduct().getId()).isEqualTo(sourceId);
        assertThat(movements.get(0).getCounterpartyCip()).isEqualTo("22222222222222222222");
        assertThat(movements.get(1).getProduct().getId()).isEqualTo(destinationId);
        assertThat(movements.get(1).getCounterpartyCip()).isEqualTo("11111111111111111111");
    }

    @Test
    void abona_saldo_de_sandbox_sin_producto_de_origen() {
        UUID productId = UUID.randomUUID();
        when(productRepositoryPort.credit(eq(productId), any(BigDecimal.class))).thenReturn(1);
        when(productRepositoryPort.findById(productId)).thenReturn(
                Optional.of(product(productId, "33333333333333333333", new BigDecimal("500.0000"))));

        ProductResponse response = service.creditProduct(productId,
                CreditProductRequest.builder().amount(new BigDecimal("500.00")).build());

        verify(productRepositoryPort).credit(productId, new BigDecimal("500.00"));
        verify(productRepositoryPort, never()).debit(any(), any());
        assertThat(response.balance()).isEqualByComparingTo(new BigDecimal("500.0000"));

        verify(productMovementRepositoryPort).create(movementCaptor.capture());
        ProductMovement movement = movementCaptor.getValue();
        assertThat(movement.getDirection()).isEqualTo(MovementDirection.CREDIT);
        assertThat(movement.getOperationType()).isEqualTo("SANDBOX_CREDIT");
        // Sin origen: el movimiento no tiene contrapartida.
        assertThat(movement.getCounterpartyCip()).isNull();
    }

    @Test
    void rechaza_un_abono_de_sandbox_no_positivo() {
        assertThatThrownBy(() -> service.creditProduct(UUID.randomUUID(),
                CreditProductRequest.builder().amount(new BigDecimal("-1.00")).build()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Amount must be greater than zero");

        verify(productRepositoryPort, never()).credit(any(), any());
    }

    @Test
    void rechaza_un_abono_a_un_producto_inexistente() {
        UUID productId = UUID.randomUUID();
        when(productRepositoryPort.findById(productId)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.creditProduct(productId,
                CreditProductRequest.builder().amount(new BigDecimal("10.00")).build()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Product not found");

        verify(productRepositoryPort, never()).credit(any(), any());
    }

    @Test
    void rechaza_un_importe_no_positivo() {
        assertThatThrownBy(() -> service.transfer(request("0.00")))
                .isInstanceOf(com.bup.account.application.exception.TransferRejectionException.class)
                .hasMessage("Amount must be greater than zero");

        verify(productRepositoryPort, never()).debit(any(), any());
    }

    @Test
    void rechaza_transferir_al_mismo_producto() {
        when(currentUserPort.getCurrentUserId()).thenReturn(account.getUserId());
        when(productRepositoryPort.findByUserIdAndAccountNumber(account.getUserId(), "1111111111111111"))
                .thenReturn(Optional.of(product(sourceId, "11111111111111111111", new BigDecimal("100.0000"))));
        when(productRepositoryPort.findByCipAndAccountNumber("11111111111111111111", "1111111111111111"))
                .thenReturn(Optional.of(product(sourceId, "11111111111111111111", new BigDecimal("100.0000"))));
        TransferRequest sameProduct = TransferRequest.builder()
                .productAccountNumber("1111111111111111")
                .destinationCip("11111111111111111111")
                .destinationAccountNumber("1111111111111111")
                .amount(new BigDecimal("10.00"))
                .build();

        assertThatThrownBy(() -> service.transfer(sameProduct))
                .isInstanceOf(com.bup.account.application.exception.TransferRejectionException.class)
                .hasMessage("Source and destination products must be different");

        verify(productRepositoryPort, never()).debit(any(), any());
    }

    @Test
    void rechaza_un_producto_origen_inexistente() {
        when(currentUserPort.getCurrentUserId()).thenReturn(account.getUserId());
        when(productRepositoryPort.findByUserIdAndAccountNumber(account.getUserId(), "1111111111111111")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.transfer(request("10.00")))
                .isInstanceOf(com.bup.account.application.exception.TransferRejectionException.class)
                .hasMessageContaining("Source product not found");

        verify(productRepositoryPort, never()).debit(any(), any());
    }

    @Test
    void rechaza_un_producto_destino_inexistente() {
        when(currentUserPort.getCurrentUserId()).thenReturn(account.getUserId());
        when(productRepositoryPort.findByUserIdAndAccountNumber(account.getUserId(), "1111111111111111"))
                .thenReturn(Optional.of(product(sourceId, "11111111111111111111", new BigDecimal("100.0000"))));
        when(productRepositoryPort.findByCipAndAccountNumber("22222222222222222222", "2222222222222222")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.transfer(request("10.00")))
                .isInstanceOf(com.bup.account.application.exception.TransferRejectionException.class)
                .hasMessageContaining("Destination product not found for CIP");

        verify(productRepositoryPort, never()).debit(any(), any());
    }

    /** El UPDATE condicionado devuelve 0 cuando no hay fondos: ahi se aborta sin acreditar nada. */
    @Test
    void rechaza_la_transferencia_sin_fondos_y_no_acredita_al_destino() {
        bothProductsExist();

        assertThatThrownBy(() -> service.transfer(request("500.00")))
                .isInstanceOf(com.bup.account.application.exception.TransferRejectionException.class)
                .hasMessageContaining("Insufficient funds")
                .satisfies(error -> assertThat(
                        ((com.bup.account.application.exception.TransferRejectionException) error).code())
                        .isEqualTo("INSUFFICIENT_FUNDS"));

        verify(productRepositoryPort, never()).credit(any(), any());
        verify(productMovementRepositoryPort, never()).create(any());
    }

    @Test
    void publica_el_evento_de_transferencia_con_el_contrato_completo() {
        bothProductsExist();
        when(currentUserPort.getCurrentUserEmail()).thenReturn("titular@bup.test");
        when(productRepositoryPort.debit(eq(sourceId), any(BigDecimal.class))).thenReturn(1);
        when(productRepositoryPort.credit(eq(destinationId), any(BigDecimal.class))).thenReturn(1);

        service.transfer(request("30.00"));

        verify(transferEventPublisherPort).publishTransferCompleted(eventCaptor.capture());
        TransferCompletedEvent event = eventCaptor.getValue();

        // El email sale del contexto, nunca del DTO de entrada.
        assertThat(event.email()).isEqualTo("titular@bup.test");
        assertThat(event.amount()).isEqualByComparingTo(new BigDecimal("30.00"));
        assertThat(event.currency()).isEqualTo("PEN");
        assertThat(event.source()).isEqualTo("11111111111111111111");
        assertThat(event.destination()).isEqualTo("22222222222222222222");
        assertThat(event.date()).isNotNull();
    }

    @Test
    void no_publica_el_evento_si_la_transferencia_no_se_aplica() {
        bothProductsExist();

        assertThatThrownBy(() -> service.transfer(request("500.00")))
                .isInstanceOf(com.bup.account.application.exception.TransferRejectionException.class);

        verify(transferEventPublisherPort, never()).publishTransferCompleted(any());
    }

    @Test
    void un_importe_invalido_no_publica_nada() {
        assertThatThrownBy(() -> service.transfer(request("0.00")))
                .isInstanceOf(com.bup.account.application.exception.TransferRejectionException.class);

        verify(transferEventPublisherPort, never()).publishTransferCompleted(any());
    }
}
