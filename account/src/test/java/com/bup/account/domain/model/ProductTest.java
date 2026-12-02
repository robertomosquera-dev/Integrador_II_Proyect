package com.bup.account.domain.model;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DisplayName("Product (producto bancario que cuelga de la Account)")
class ProductTest {

    private static final String CARD = "1234567890123456";
    private static final String NUMBER = "12345678901234567890";

    private static Product newProduct() {
        return Product.builder()
                .account(Account.builder().userId(UUID.randomUUID()).build())
                .type(ProductType.SAVINGS)
                .alias("Mis ahorros")
                .build();
    }

    @Nested
    @DisplayName("open()")
    class Open {

        @Test
        void deja_el_producto_activo_y_sin_saldo() {
            Product product = newProduct();

            product.open();

            assertThat(product.getStatus()).isEqualTo(ProductStatus.ACTIVE);
            assertThat(product.getBalance()).isEqualByComparingTo(BigDecimal.ZERO);
        }

        @Test
        void aplica_los_valores_por_defecto_del_builder() {
            Product product = newProduct();

            assertThat(product.getCurrency()).isEqualTo("PEN");
            assertThat(product.getOpenedAt()).isNotNull();
        }

        @Test
        void rechaza_reabrir_un_producto_ya_abierto() {
            Product product = newProduct();
            product.open();

            assertThatThrownBy(product::open)
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessage("Product already opened");
        }
    }

    @Nested
    @DisplayName("addCardNumber()")
    class AddCardNumber {

        @Test
        void asigna_el_numero_de_tarjeta() {
            Product product = newProduct();

            product.addCardNumber(CARD);

            assertThat(product.getCardNumber()).isEqualTo(CARD);
        }

        @Test
        void rechaza_sobrescribir_una_tarjeta_existente() {
            Product product = newProduct();
            product.addCardNumber(CARD);

            assertThatThrownBy(() -> product.addCardNumber(CARD))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessage("Card number already exists");
        }

        @Test
        void rechaza_una_longitud_distinta_de_16() {
            assertThatThrownBy(() -> newProduct().addCardNumber("123"))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessage("Card number must be 16 digits");
        }
    }

    @Nested
    @DisplayName("addCip()")
    class AddCip {

        @Test
        void asigna_el_numero_de_cuenta() {
            Product product = newProduct();

            product.addCip(NUMBER);

            assertThat(product.getCip()).isEqualTo(NUMBER);
        }

        /** Regresion: la guarda miraba cardNumber, asi que este caso no lanzaba nada. */
        @Test
        void rechaza_sobrescribir_un_numero_de_cuenta_existente() {
            Product product = newProduct();
            product.addCip(NUMBER);

            assertThatThrownBy(() -> product.addCip(NUMBER))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessage("CIP already exists");
        }

        /** Regresion: la guarda miraba cardNumber, asi que en este orden fallaba sin motivo. */
        @Test
        void no_le_afecta_que_la_tarjeta_ya_este_asignada() {
            Product product = newProduct();
            product.addCardNumber(CARD);

            assertThatCode(() -> product.addCip(NUMBER)).doesNotThrowAnyException();
            assertThat(product.getCip()).isEqualTo(NUMBER);
        }

        @Test
        void rechaza_una_longitud_distinta_de_20() {
            assertThatThrownBy(() -> newProduct().addCip("123"))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessage("CIP must be 20 digits");
        }
    }

    @Nested
    @DisplayName("changeStatus()")
    class ChangeStatus {
        @Test
        void pausa_reactiva_y_cierra_sin_saldo() {
            Product product = newProduct();
            product.open();
            product.changeStatus(ProductStatus.INACTIVE);
            assertThat(product.getStatus()).isEqualTo(ProductStatus.INACTIVE);
            product.changeStatus(ProductStatus.ACTIVE);
            product.changeStatus(ProductStatus.CLOSED);
            assertThat(product.getStatus()).isEqualTo(ProductStatus.CLOSED);
            assertThat(product.getClosedAt()).isNotNull();
            assertThatThrownBy(() -> product.changeStatus(ProductStatus.ACTIVE))
                    .isInstanceOf(IllegalStateException.class);
        }

        @Test
        void no_acepta_mismo_estado_ni_nulo() {
            Product product = newProduct();
            product.open();
            assertThatThrownBy(() -> product.changeStatus(ProductStatus.ACTIVE))
                    .isInstanceOf(IllegalStateException.class);
            assertThatThrownBy(() -> product.changeStatus(null))
                    .isInstanceOf(IllegalStateException.class);
        }

        @Test
        void no_cierra_si_tiene_saldo() {
            Product product = Product.builder().status(ProductStatus.ACTIVE)
                    .balance(new BigDecimal("0.0001")).build();
            assertThatThrownBy(() -> product.changeStatus(ProductStatus.CLOSED))
                    .isInstanceOf(IllegalStateException.class).hasMessageContaining("balance");
            assertThat(product.getStatus()).isEqualTo(ProductStatus.ACTIVE);
            assertThat(product.getClosedAt()).isNull();
        }
    }
}
