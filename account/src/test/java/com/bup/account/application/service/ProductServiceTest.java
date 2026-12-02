package com.bup.account.application.service;

import com.bup.account.application.dto.CreateProductRequest;
import com.bup.account.application.dto.DestinationProductResponse;
import com.bup.account.application.dto.ProductMovementResponse;
import com.bup.account.application.dto.ProductResponse;
import com.bup.account.application.dto.UpdateProductAliasRequest;
import com.bup.account.application.dto.UpdateProductStatusRequest;
import com.bup.account.application.mapper.ProductDtoMapper;
import com.bup.account.application.mapper.ProductMovementDtoMapper;
import com.bup.account.application.port.out.AccountRepositoryPort;
import com.bup.account.application.port.out.CurrentUserPort;
import com.bup.account.application.port.out.ProductMovementRepositoryPort;
import com.bup.account.application.port.out.ProductRepositoryPort;
import com.bup.account.domain.model.Account;
import com.bup.account.domain.model.AccountStatus;
import com.bup.account.domain.model.MovementDirection;
import com.bup.account.domain.model.Product;
import com.bup.account.domain.model.ProductMovement;
import com.bup.account.domain.model.ProductStatus;
import com.bup.account.domain.model.ProductType;
import com.bup.account.support.data.AccountTestData;
import com.bup.account.support.data.ProductTestData;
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
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ProductServiceTest {

    @Test
    void historial_ajeno_se_rechaza_antes_de_consultar_movimientos() {
        UUID productId = ProductTestData.PRODUCT_ID;
        var other = AccountTestData.activeAccount().userId(UUID.fromString("00000000-0000-0000-0000-000000000002")).build();
        when(currentUserPort.getCurrentUserId()).thenReturn(currentUserId);
        when(productRepositoryPort.findById(productId)).thenReturn(Optional.of(
                ProductTestData.activeProduct().account(other).build()));

        assertThatThrownBy(() -> service.getProductHistory(productId, 0, 20))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("Product does not belong to the current user");
        org.mockito.Mockito.verifyNoInteractions(productMovementRepositoryPort);
    }

    @Test
    void detalle_ajeno_se_rechaza_antes_de_buscar_la_operacion() {
        UUID productId = ProductTestData.PRODUCT_ID;
        var other = AccountTestData.activeAccount().userId(UUID.fromString("00000000-0000-0000-0000-000000000002")).build();
        when(currentUserPort.getCurrentUserId()).thenReturn(currentUserId);
        when(productRepositoryPort.findById(productId)).thenReturn(Optional.of(
                ProductTestData.activeProduct().account(other).build()));

        assertThatThrownBy(() -> service.getProductMovementDetail(productId,
                UUID.fromString("00000000-0000-0000-0000-000000000501")))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("Product does not belong to the current user");
        org.mockito.Mockito.verifyNoInteractions(productMovementRepositoryPort);
    }

    @Mock
    private ProductRepositoryPort productRepositoryPort;

    @Mock
    private AccountRepositoryPort accountRepositoryPort;

    @Mock
    private CurrentUserPort currentUserPort;

    @Mock
    private ProductMovementRepositoryPort productMovementRepositoryPort;

    @Mock
    private ProductQrGeneratorService productQrGeneratorService;

    @Captor
    private ArgumentCaptor<Product> productCaptor;

    private ProductService service;

    private final UUID currentUserId = UUID.randomUUID();

    private final Account currentAccount = AccountTestData.activeAccount().userId(currentUserId).build();

    @BeforeEach
    void setUp() {
        service = new ProductService(productRepositoryPort, accountRepositoryPort, currentUserPort,
                productMovementRepositoryPort, Mappers.getMapper(ProductDtoMapper.class),
                Mappers.getMapper(ProductMovementDtoMapper.class), productQrGeneratorService);
    }

    private void currentUserHasAccount() {
        when(currentUserPort.getCurrentUserId()).thenReturn(currentUserId);
        when(accountRepositoryPort.findByUserIdForUpdate(currentUserId)).thenReturn(Optional.of(currentAccount));
    }

    private CreateProductRequest request(ProductType type) {
        return ProductTestData.createRequest(type, "Mis ahorros");
    }

    @Test
    void fuerza_saldo_cero_moneda_pen_y_estado_activo() {
        currentUserHasAccount();
        when(productRepositoryPort.countActiveByAccountId(currentAccount.getId())).thenReturn(0L);
        when(productRepositoryPort.create(any(Product.class))).thenAnswer(call -> call.getArgument(0));

        ProductResponse response = service.createProduct(request(ProductType.CHECKING));

        verify(productRepositoryPort).create(productCaptor.capture());
        Product created = productCaptor.getValue();

        assertThat(created.getBalance()).isEqualByComparingTo(BigDecimal.ZERO);
        assertThat(created.getCurrency()).isEqualTo("PEN");
        assertThat(created.getStatus()).isEqualTo(ProductStatus.ACTIVE);
        assertThat(created.getType()).isEqualTo(ProductType.CHECKING);
        assertThat(created.getAccount()).isSameAs(currentAccount);
        assertThat(created.getCip()).hasSize(20).containsOnlyDigits();
        assertThat(created.getCardNumber()).hasSize(16).containsOnlyDigits();
        assertThat(response.currency()).isEqualTo("PEN");
    }

    @Test
    void permite_hasta_tres_productos_activos() {
        currentUserHasAccount();
        when(productRepositoryPort.countActiveByAccountId(currentAccount.getId())).thenReturn(2L);
        when(productRepositoryPort.create(any(Product.class))).thenAnswer(call -> call.getArgument(0));

        service.createProduct(request(ProductType.SAVINGS));

        verify(productRepositoryPort).create(any(Product.class));
    }

    @Test
    void rechaza_el_cuarto_producto_activo() {
        currentUserHasAccount();
        when(productRepositoryPort.countActiveByAccountId(currentAccount.getId())).thenReturn(3L);

        assertThatThrownBy(() -> service.createProduct(request(ProductType.SAVINGS)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("maximum of 3 active products");

        verify(productRepositoryPort, never()).create(any(Product.class));
    }

    @Test
    void cuenta_suspendida_no_puede_crear_productos() {
        Account suspended = Account.builder().id(UUID.randomUUID()).userId(currentUserId)
                .status(AccountStatus.SUSPENDED).build();
        when(currentUserPort.getCurrentUserId()).thenReturn(currentUserId);
        when(accountRepositoryPort.findByUserIdForUpdate(currentUserId)).thenReturn(Optional.of(suspended));

        assertThatThrownBy(() -> service.createProduct(request(ProductType.SAVINGS)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Account is not active");
        verify(productRepositoryPort, never()).create(any(Product.class));
    }

    @Test
    void lista_solo_los_productos_del_usuario_actual() {
        when(currentUserPort.getCurrentUserId()).thenReturn(currentUserId);
        when(productRepositoryPort.findByUserId(currentUserId)).thenReturn(List.of(
                Product.builder()
                        .id(UUID.randomUUID())
                        .account(currentAccount)
                        .type(ProductType.SAVINGS)
                        .alias("Cuenta bancaria")
                        .balance(BigDecimal.ZERO)
                        .build()));

        List<ProductResponse> products = service.getProducts();

        assertThat(products).hasSize(1);
        assertThat(products.getFirst().alias()).isEqualTo("Cuenta bancaria");
        verify(productRepositoryPort).findByUserId(currentUserId);
    }

    private Product ownedProduct(UUID productId) {
        return Product.builder()
                .id(productId)
                .account(currentAccount)
                .type(ProductType.SAVINGS)
                .alias("Cuenta bancaria")
                .balance(new BigDecimal("1500.00"))
                .status(com.bup.account.domain.model.ProductStatus.ACTIVE)
                .build();
    }

    @Test
    void genera_el_qr_con_los_datos_del_destinatario_activo() throws Exception {
        String cip = "12345678901234567890";
        Product destination = Product.builder().id(UUID.randomUUID()).account(currentAccount)
                .cip(cip).cardNumber("1234567890123456").status(ProductStatus.ACTIVE).build();
        byte[] png = {1, 2, 3};
        when(productRepositoryPort.findByCip(cip)).thenReturn(Optional.of(destination));
        when(productQrGeneratorService.generateQr(any(DestinationProductResponse.class))).thenReturn(png);

        assertThat(service.generateQr(cip)).isSameAs(png);

        ArgumentCaptor<DestinationProductResponse> destinationCaptor =
                ArgumentCaptor.forClass(DestinationProductResponse.class);
        verify(productQrGeneratorService).generateQr(destinationCaptor.capture());
        assertThat(destinationCaptor.getValue().cip()).isEqualTo(cip);
        assertThat(destinationCaptor.getValue().destinationAccountNumber()).isEqualTo("1234567890123456");
    }

    @Test
    void no_genera_qr_si_la_cuenta_destino_esta_suspendida() throws Exception {
        String cip = "12345678901234567890";
        Account suspended = Account.builder().id(UUID.randomUUID()).status(AccountStatus.SUSPENDED).build();
        Product destination = Product.builder().id(UUID.randomUUID()).account(suspended)
                .cip(cip).status(ProductStatus.ACTIVE).build();
        when(productRepositoryPort.findByCip(cip)).thenReturn(Optional.of(destination));

        assertThatThrownBy(() -> service.generateQr(cip))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Active destination product not found");
        verify(productQrGeneratorService, never()).generateQr(any());
    }

    @Test
    void consulta_un_producto_propio_con_su_saldo() {
        UUID productId = UUID.randomUUID();
        when(currentUserPort.getCurrentUserId()).thenReturn(currentUserId);
        when(productRepositoryPort.findById(productId)).thenReturn(Optional.of(ownedProduct(productId)));

        ProductResponse response = service.getProduct(productId);

        assertThat(response.id()).isEqualTo(productId);
        assertThat(response.type()).isEqualTo(ProductType.SAVINGS);
        assertThat(response.alias()).isEqualTo("Cuenta bancaria");
        assertThat(response.balance()).isEqualByComparingTo(new BigDecimal("1500.00"));
        assertThat(response.currency()).isEqualTo("PEN");
        assertThat(response.status()).isEqualTo(com.bup.account.domain.model.ProductStatus.ACTIVE);
    }

    @Test
    void rechaza_consultar_un_producto_inexistente() {
        UUID productId = UUID.randomUUID();
        when(productRepositoryPort.findById(productId)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.getProduct(productId))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Product not found");
    }

    @Test
    void rechaza_consultar_un_producto_de_otro_usuario() {
        UUID productId = UUID.randomUUID();
        Account otherAccount = Account.builder().id(UUID.randomUUID()).userId(UUID.randomUUID()).build();
        when(currentUserPort.getCurrentUserId()).thenReturn(currentUserId);
        when(productRepositoryPort.findById(productId)).thenReturn(Optional.of(
                Product.builder().id(productId).account(otherAccount).alias("Ajeno").build()));

        assertThatThrownBy(() -> service.getProduct(productId))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("Product does not belong to the current user");
    }

    @Test
    void consulta_los_movimientos_de_un_producto_propio() {
        UUID productId = UUID.randomUUID();
        Product product = ownedProduct(productId);
        when(currentUserPort.getCurrentUserId()).thenReturn(currentUserId);
        when(productRepositoryPort.findById(productId)).thenReturn(Optional.of(product));
        when(productMovementRepositoryPort.findByProductId(productId)).thenReturn(List.of(
                ProductMovement.builder()
                        .id(UUID.randomUUID())
                        .product(product)
                        .operationId(UUID.randomUUID())
                        .operationType("TRANSFER")
                        .direction(MovementDirection.DEBIT)
                        .amount(new BigDecimal("150.00"))
                        .balanceAfter(new BigDecimal("850.00"))
                        .counterpartyCip("12345678901234567890")
                        .build()));

        List<ProductMovementResponse> movements = service.getProductMovements(productId);

        assertThat(movements).hasSize(1);
        assertThat(movements.getFirst().operationType()).isEqualTo("TRANSFER");
        assertThat(movements.getFirst().direction()).isEqualTo(MovementDirection.DEBIT);
        assertThat(movements.getFirst().amount()).isEqualByComparingTo(new BigDecimal("150.00"));
        assertThat(movements.getFirst().balanceAfter()).isEqualByComparingTo(new BigDecimal("850.00"));
    }

    @Test
    void devuelve_una_lista_vacia_si_el_producto_no_tiene_movimientos() {
        UUID productId = UUID.randomUUID();
        when(currentUserPort.getCurrentUserId()).thenReturn(currentUserId);
        when(productRepositoryPort.findById(productId)).thenReturn(Optional.of(ownedProduct(productId)));
        when(productMovementRepositoryPort.findByProductId(productId)).thenReturn(List.of());

        assertThat(service.getProductMovements(productId)).isEmpty();
    }

    @Test
    void rechaza_consultar_los_movimientos_de_un_producto_de_otro_usuario() {
        UUID productId = UUID.randomUUID();
        Account otherAccount = Account.builder().id(UUID.randomUUID()).userId(UUID.randomUUID()).build();
        when(currentUserPort.getCurrentUserId()).thenReturn(currentUserId);
        when(productRepositoryPort.findById(productId)).thenReturn(Optional.of(
                Product.builder().id(productId).account(otherAccount).alias("Ajeno").build()));

        assertThatThrownBy(() -> service.getProductMovements(productId))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("Product does not belong to the current user");

        // No se llega a tocar el historial si el producto no es del usuario.
        verify(productMovementRepositoryPort, never()).findByProductId(any());
    }

    @Test
    void cambia_el_alias_de_un_producto_propio() {
        UUID productId = UUID.randomUUID();
        when(currentUserPort.getCurrentUserId()).thenReturn(currentUserId);
        when(productRepositoryPort.findById(productId)).thenReturn(Optional.of(
                Product.builder().id(productId).account(currentAccount).alias("Cuenta bancaria").build()));
        when(productRepositoryPort.update(any(Product.class))).thenAnswer(call -> call.getArgument(0));

        ProductResponse response = service.updateAlias(productId,
                UpdateProductAliasRequest.builder().alias("Viajes").build());

        assertThat(response.alias()).isEqualTo("Viajes");
    }

    @Test
    void rechaza_cambiar_el_alias_de_un_producto_de_otro_usuario() {
        UUID productId = UUID.randomUUID();
        Account otherAccount = Account.builder().id(UUID.randomUUID()).userId(UUID.randomUUID()).build();

        when(currentUserPort.getCurrentUserId()).thenReturn(currentUserId);
        when(productRepositoryPort.findById(productId)).thenReturn(Optional.of(
                Product.builder().id(productId).account(otherAccount).alias("Ajeno").build()));

        assertThatThrownBy(() -> service.updateAlias(productId,
                UpdateProductAliasRequest.builder().alias("Robado").build()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("Product does not belong to the current user");

        verify(productRepositoryPort, never()).update(any(Product.class));
    }

    @Test
    void pausa_y_reactiva_un_producto_propio_sin_cambiar_su_saldo() {
        currentUserHasAccount();
        UUID productId = UUID.randomUUID();
        Product product = ownedProduct(productId);
        when(productRepositoryPort.findByIdForUpdate(productId)).thenReturn(Optional.of(product));
        when(productRepositoryPort.update(any(Product.class))).thenAnswer(call -> call.getArgument(0));

        assertThat(service.changeStatus(productId, new UpdateProductStatusRequest(ProductStatus.INACTIVE)).status())
                .isEqualTo(ProductStatus.INACTIVE);
        assertThat(service.changeStatus(productId, new UpdateProductStatusRequest(ProductStatus.ACTIVE)).status())
                .isEqualTo(ProductStatus.ACTIVE);
        assertThat(product.getBalance()).isEqualByComparingTo("1500.00");
    }

    @Test
    void rechaza_reactivar_si_ya_hay_tres_productos_activos() {
        currentUserHasAccount();
        UUID productId = UUID.randomUUID();
        Product product = Product.builder().id(productId).account(currentAccount)
                .status(ProductStatus.INACTIVE).balance(BigDecimal.ZERO).build();
        when(productRepositoryPort.findByIdForUpdate(productId)).thenReturn(Optional.of(product));
        when(productRepositoryPort.countActiveByAccountId(currentAccount.getId())).thenReturn(3L);

        assertThatThrownBy(() -> service.changeStatus(productId,
                new UpdateProductStatusRequest(ProductStatus.ACTIVE)))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("maximum of 3");
        assertThat(product.getStatus()).isEqualTo(ProductStatus.INACTIVE);
        verify(productRepositoryPort, never()).update(any());
    }

    @Test
    void rechaza_cerrar_producto_con_saldo_y_no_lo_persiste() {
        currentUserHasAccount();
        UUID productId = UUID.randomUUID();
        when(productRepositoryPort.findByIdForUpdate(productId))
                .thenReturn(Optional.of(ownedProduct(productId)));

        assertThatThrownBy(() -> service.changeStatus(productId,
                new UpdateProductStatusRequest(ProductStatus.CLOSED)))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("balance");
        verify(productRepositoryPort, never()).update(any());
    }
}
