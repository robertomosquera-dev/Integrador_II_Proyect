package com.bup.account.application.service;

import com.bup.account.application.dto.CreateProductRequest;
import com.bup.account.application.dto.DestinationProductResponse;
import com.bup.account.application.dto.ProductMovementResponse;
import com.bup.account.application.dto.ProductMovementDetailResponse;
import com.bup.account.application.dto.PageResponse;
import com.bup.account.application.dto.ProductResponse;
import com.bup.account.application.dto.UpdateProductAliasRequest;
import com.bup.account.application.dto.UpdateProductStatusRequest;
import com.bup.account.application.dto.ValidProductRequest;
import com.bup.account.application.mapper.ProductDtoMapper;
import com.bup.account.application.mapper.ProductMovementDtoMapper;
import com.bup.account.application.port.in.ChangeProductStatusUseCase;
import com.bup.account.application.port.in.CreateProductUseCase;
import com.bup.account.application.port.in.FindDestinationProductUseCase;
import com.bup.account.application.port.in.GenerateProductQrUseCase;
import com.bup.account.application.port.in.GetProductMovementsUseCase;
import com.bup.account.application.port.in.GetProductUseCase;
import com.bup.account.application.port.in.GetProductsUseCase;
import com.bup.account.application.port.in.GetProductHistoryUseCase;
import com.bup.account.application.port.in.GetProductMovementDetailUseCase;
import com.bup.account.application.port.in.UpdateProductAliasUseCase;
import com.bup.account.application.port.in.ValidProductUseCase;
import com.bup.account.application.port.out.AccountRepositoryPort;
import com.bup.account.application.port.out.CurrentUserPort;
import com.bup.account.application.port.out.ProductMovementRepositoryPort;
import com.bup.account.application.port.out.ProductRepositoryPort;
import com.bup.account.domain.model.Account;
import com.bup.account.domain.model.AccountStatus;
import com.bup.account.domain.model.Product;
import com.bup.account.domain.model.ProductMovement;
import com.bup.account.domain.model.ProductStatus;
import com.bup.account.domain.model.ProductType;
import com.bup.account.infrastructure.utils.CodeGenerator;
import com.google.zxing.WriterException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.transaction.annotation.Transactional;

import java.io.IOException;
import java.util.List;
import java.util.UUID;

/**
 * Casos de uso de producto. El usuario nunca viaja en los DTO: sale de {@link CurrentUserPort},
 * y toda operacion se resuelve dentro de la Account de ese usuario.
 */
@Service
@RequiredArgsConstructor
public class ProductService implements CreateProductUseCase, GetProductsUseCase, GetProductUseCase,
        GetProductMovementsUseCase, UpdateProductAliasUseCase, FindDestinationProductUseCase,
        ValidProductUseCase, GenerateProductQrUseCase, ChangeProductStatusUseCase, GetProductHistoryUseCase,
        GetProductMovementDetailUseCase {

    /** Moneda unica de la plataforma. */
    private static final String CURRENCY = "PEN";

    private final ProductRepositoryPort productRepositoryPort;

    private final AccountRepositoryPort accountRepositoryPort;

    private final CurrentUserPort currentUserPort;

    private final ProductMovementRepositoryPort productMovementRepositoryPort;

    private final ProductDtoMapper productDtoMapper;

    private final ProductMovementDtoMapper productMovementDtoMapper;

    private final ProductQrGeneratorService productQrGeneratorService;

    //Esta funcion solo lo puede hacer el usuario, el admin no.
    @Override
    @Transactional
    public ProductResponse createProduct(CreateProductRequest request) {

        return createProduct(currentAccountForUpdate(), request);
    }

    @Override
    @Transactional
    public ProductResponse createInitialProduct(UUID userId) {
        Account account = accountRepositoryPort.findByUserIdForUpdate(userId)
                .orElseThrow(() -> new IllegalStateException("User has no account: " + userId));
        return createProduct(account, new CreateProductRequest(ProductType.SAVINGS, "Cuenta bancaria"));
    }

    private ProductResponse createProduct(Account account, CreateProductRequest request) {
        requireActiveAccount(account);

        long active = productRepositoryPort.countActiveByAccountId(account.getId());
        if (active >= Product.MAX_ACTIVE_PRODUCTS) {
            throw new IllegalStateException(
                    "Account already has the maximum of " + Product.MAX_ACTIVE_PRODUCTS + " active products");
        }

        Product product = Product.builder()
                .account(account)
                .type(request.type())
                .alias(request.alias())
                .currency(CURRENCY)
                .build();

        product.addCip(CodeGenerator.generateRandomNumberString(20));
        product.addCardNumber(CodeGenerator.generateRandomNumberString(16));
        product.open();

        return productDtoMapper.toResponse(productRepositoryPort.create(product));
    }

    //Esta funcion solo lo puede hacer el usuario, el admin no.
    @Override
    @Transactional(readOnly = true)
    public List<ProductResponse> getProducts() {
        return productDtoMapper.toResponseList(
                productRepositoryPort.findByUserId(currentUserPort.getCurrentUserId()));
    }

    //Esta funcion solo lo puede hacer el usuario, el admin no.
    @Override
    @Transactional(readOnly = true)
    public ProductResponse getProduct(UUID productId) {
        return productDtoMapper.toResponse(findOwnedProduct(productId));
    }

    @Override
    @Transactional(readOnly = true)
    public DestinationProductResponse findDestinationByCip(String cip) {
        Product product = productRepositoryPort.findByCip(cip)
                .filter(candidate -> candidate.getStatus() == ProductStatus.ACTIVE)
                .filter(candidate -> candidate.getAccount().getStatus() == AccountStatus.ACTIVE)
                .orElseThrow(() -> new IllegalArgumentException("Active destination product not found for CIP: " + cip));

        return DestinationProductResponse.builder()
                .cip(product.getCip())
                .destinationAccountNumber(product.getCardNumber())
                .ownerFullName(product.getAccount().getOwnerFullName())
                .build();
    }

    @Override
    @Transactional(readOnly = true)
    public byte[] generateQr(String cip) {
        DestinationProductResponse destination = findDestinationByCip(cip);
        try {
            return productQrGeneratorService.generateQr(destination);
        } catch (WriterException | IOException exception) {
            throw new IllegalStateException("Could not generate product QR", exception);
        }
    }

    //Esta funcion solo lo puede hacer el usuario, el admin no.
    @Override
    @Transactional(readOnly = true)
    public boolean validProduct(ValidProductRequest request) {
        Product product = productRepositoryPort.findByCardNumber(request.productAccountNumber())
                .filter(candidate -> candidate.getStatus() == ProductStatus.ACTIVE)
                .filter(candidate -> candidate.getAccount().getStatus() == AccountStatus.ACTIVE)
                .orElseThrow(() -> new IllegalArgumentException("Active source product not found"));

        UUID currentUserId = currentUserPort.getCurrentUserId();
        if (!currentUserId.equals(product.getAccount().getUserId())) {
            throw new IllegalStateException("Product does not belong to the current user");
        }

        return product.getBalance().compareTo(request.amount()) >= 0;
    }

    //Esta funcion solo lo puede hacer el usuario, el admin no.
    @Override
    @Transactional(readOnly = true)
    public List<ProductMovementResponse> getProductMovements(UUID productId) {
        // La pertenencia se comprueba antes de leer nada del historial.
        findOwnedProduct(productId);

        return productMovementDtoMapper.toResponseList(
                productMovementRepositoryPort.findByProductId(productId));
    }

    @Override
    @Transactional(readOnly = true)
    public PageResponse<ProductMovementResponse> getProductHistory(UUID productId, int page, int size) {
        findOwnedProduct(productId);
        return productHistoryPage(productId, page, size);
    }

    @Transactional(readOnly = true)
    public PageResponse<ProductMovementResponse> getObservedProductHistory(UUID owner, UUID productId, int page, int size) {
        var product = productRepositoryPort.findById(productId)
                .filter(candidate -> owner.equals(candidate.getAccount().getUserId()))
                .orElseThrow(() -> new IllegalArgumentException("Product not found for this owner"));
        return productHistoryPage(product.getId(), page, size);
    }

    private PageResponse<ProductMovementResponse> productHistoryPage(UUID productId, int page, int size) {
        if (page < 0 || size < 1 || size > 100) {
            throw new IllegalArgumentException("page must be >= 0 and size must be between 1 and 100");
        }
        var movements = productMovementRepositoryPort.findByProductId(productId,
                PageRequest.of(page, size, Sort.by(Sort.Direction.DESC, "createdAt", "id")));
        return new PageResponse<>(productMovementDtoMapper.toResponseList(movements.getContent()),
                movements.getNumber(), movements.getSize(), movements.getTotalElements(), movements.getTotalPages());
    }

    @Override
    @Transactional(readOnly = true)
    public ProductMovementDetailResponse getProductMovementDetail(UUID productId, UUID operationId) {
        findOwnedProduct(productId);
        ProductMovement movement = productMovementRepositoryPort.findByProductIdAndOperationId(productId, operationId)
                .orElseThrow(() -> new IllegalArgumentException("Movement not found for product: " + productId
                        + " and operation: " + operationId));
        return productMovementDtoMapper.toDetailResponse(movement);
    }

    //Esta funcion solo lo puede hacer el usuario, el admin no.
    @Override
    @Transactional
    public ProductResponse updateAlias(UUID productId, UpdateProductAliasRequest request) {

        Product product = findOwnedProduct(productId);
        requireActiveAccount(product.getAccount());

        product.changeAlias(request.alias());

        return productDtoMapper.toResponse(productRepositoryPort.update(product));
    }

    @Override
    @Transactional
    public ProductResponse changeStatus(UUID productId, UpdateProductStatusRequest request) {
        Account account = currentAccountForUpdate();
        requireActiveAccount(account);

        Product product = productRepositoryPort.findByIdForUpdate(productId)
                .orElseThrow(() -> new IllegalArgumentException("Product not found: " + productId));
        if (!account.getId().equals(product.getAccount().getId())) {
            throw new IllegalStateException("Product does not belong to the current user");
        }

        ProductStatus target = request.status();
        product.getStatus().validateTransitionTo(target);
        if (target == ProductStatus.ACTIVE
                && productRepositoryPort.countActiveByAccountId(account.getId()) >= Product.MAX_ACTIVE_PRODUCTS) {
            throw new IllegalStateException(
                    "Account already has the maximum of " + Product.MAX_ACTIVE_PRODUCTS + " active products");
        }

        product.changeStatus(target);
        return productDtoMapper.toResponse(productRepositoryPort.update(product));
    }


    /**
     * Producto del usuario actual. Conocer el productId no basta: el producto debe colgar de la
     * Account del usuario, o la consulta se rechaza aunque el UUID sea correcto.
     */
    private Product findOwnedProduct(UUID productId) {

        Product product = productRepositoryPort.findById(productId)
                .orElseThrow(() -> new IllegalArgumentException("Product not found: " + productId));

        UUID currentUserId = currentUserPort.getCurrentUserId();
        if (!currentUserId.equals(product.getAccount().getUserId())) {
            throw new IllegalStateException("Product does not belong to the current user");
        }

        return product;
    }

    //Busca la cuenta del usuario actual
    private Account currentAccountForUpdate() {
        UUID currentUserId = currentUserPort.getCurrentUserId();
        return accountRepositoryPort.findByUserIdForUpdate(currentUserId)
                .orElseThrow(() -> new IllegalStateException("User has no account: " + currentUserId));
    }

    //Requiere que la cuenta del usuario actual esté activa
    private void requireActiveAccount(Account account) {
        if (account.getStatus() != AccountStatus.ACTIVE) {
            throw new IllegalStateException("Account is not active: " + account.getId());
        }
    }
}
