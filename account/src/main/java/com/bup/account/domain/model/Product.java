package com.bup.account.domain.model;

import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;

/**
 * Producto bancario concreto que pertenece a la {@link Account} de un usuario: aqui viven el
 * saldo, el alias y el tipo (SAVINGS / CHECKING).
 * <p>
 * La referencia a la Account va en un solo sentido: Account no conoce sus productos, por lo que
 * el grafo no tiene ciclos y ningun mapeo puede desbordarse.
 */
@Getter
@Builder
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class Product {

    /** Maximo de productos ACTIVOS que puede tener una Account. Limite total, no por tipo. */
    public static final int MAX_ACTIVE_PRODUCTS = 3;

    private UUID id;

    private Account account;

    private ProductType type;

    private String alias;

    private BigDecimal balance;

    @Builder.Default
    private String currency = "PEN";

    private ProductStatus status;

    private String cip;

    private String cardNumber;

    @Builder.Default
    private LocalDateTime openedAt = LocalDateTime.now();

    private LocalDateTime closedAt;

    private LocalDateTime createdAt;

    private LocalDateTime updatedAt;


    public void open(){
        if (status != null || balance != null){
            throw new IllegalStateException("Product already opened");
        }
        this.status = ProductStatus.ACTIVE;
        this.balance = BigDecimal.ZERO;
    }

    public void changeStatus(ProductStatus newStatus) {
        if (status == null) {
            throw new IllegalStateException("Product is not open");
        }
        status.validateTransitionTo(newStatus);
        if (newStatus == ProductStatus.CLOSED) {
            if (balance == null || balance.signum() != 0) {
                throw new IllegalStateException("Product with a balance cannot be closed");
            }
            closedAt = LocalDateTime.now();
        }
        status = newStatus;
    }

    /** El alias es el unico dato del producto que el usuario puede cambiar libremente. */
    public void changeAlias(String newAlias){
        if (newAlias == null || newAlias.isBlank()){
            throw new IllegalArgumentException("Alias must not be blank");
        }
        if (newAlias.length() > 255){
            throw new IllegalArgumentException("Alias must be at most 255 characters");
        }
        this.alias = newAlias;
    }

    public void addCardNumber(String code){
        if (cardNumber != null){
            throw new IllegalStateException("Card number already exists");
        }
        if(code.length() != 16){
            throw new IllegalArgumentException("Card number must be 16 digits");
        }
        this.cardNumber = code;
    }

    public void addCip(String code){
        if (cip != null){
            throw new IllegalStateException("CIP already exists");
        }
        if(code == null || !code.matches("\\d{20}")){
            throw new IllegalArgumentException("CIP must be 20 digits");
        }
        this.cip = code;
    }

}
