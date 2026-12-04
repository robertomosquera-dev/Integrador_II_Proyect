package com.bup.notification.unit.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import com.bup.notification.client.EmailService;
import com.bup.notification.dto.AccountStatusChangedEvent;
import com.bup.notification.dto.FraudResultEmailRequest;
import com.bup.notification.dto.SuspiciousTransferEmailRequest;
import com.bup.notification.dto.TransferCompletedEvent;
import com.bup.notification.dto.VerificationCodeEmailRequest;
import com.bup.notification.dto.WelcomeEmailRequest;
import com.bup.notification.service.*;
import com.bup.notification.template.EmailTemplateRenderer;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.core.io.DefaultResourceLoader;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * Comprueba que cada tipo de notificacion elige su plantilla, inyecta sus variables y sale por el
 * unico punto de envio. Resend esta mockeado a traves de {@link EmailService}.
 */
class NotificationServiceTest {

    private static final LocalDateTime DATE = LocalDateTime.of(2026, 9, 6, 17, 0);

    private final EmailService emailService = mock(EmailService.class);
    private final NotificationService notificationService =
            new NotificationService(
                    new EmailTemplateRenderer(new DefaultResourceLoader(), "Banking Planning", ""),
                    emailService);

    private SentEmail capture() {
        ArgumentCaptor<String> to = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<String> subject = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<String> html = ArgumentCaptor.forClass(String.class);
        verify(emailService).sendEmail(to.capture(), subject.capture(), html.capture());
        return new SentEmail(to.getValue(), subject.getValue(), html.getValue());
    }

    private record SentEmail(String to, String subject, String html) {}

    @Test
    void sendsTheWelcomeEmailWithItsTemplate() {
        notificationService.sendWelcome(
                WelcomeEmailRequest.builder().email("ana@example.test").userName("Ana").build());

        SentEmail sent = capture();
        assertThat(sent.to()).isEqualTo("ana@example.test");
        assertThat(sent.subject()).isEqualTo("Te damos la bienvenida a Banking Planning");
        assertThat(sent.html()).contains("Hola Ana,").contains("Tu cuenta fue creada");
        assertThat(sent.html()).doesNotContain("{{");
    }

    @Test
    void putsTheVerificationCodeInTheTemplateExactlyAsItArrives() {
        notificationService.sendVerificationCode(
                VerificationCodeEmailRequest.builder()
                        .email("ana@example.test")
                        .userName("Ana")
                        .verificationCode("483921")
                        .purpose("Cambio de dispositivo")
                        .expiresIn("15 minutos")
                        .build());

        SentEmail sent = capture();
        assertThat(sent.subject()).isEqualTo("Tu código de verificación");
        assertThat(sent.html()).contains("483921");
        assertThat(sent.html()).contains("Cambio de dispositivo").contains("15 minutos");
    }

    @Test
    void neitherGeneratesNorValidatesTheVerificationCode() {
        // Un codigo con cualquier forma sale igual: aqui no hay reglas de longitud, formato ni
        // caducidad.
        notificationService.sendVerificationCode(
                VerificationCodeEmailRequest.builder()
                        .email("ana@example.test")
                        .userName("Ana")
                        .verificationCode("ZZ-000")
                        .build());

        SentEmail sent = capture();
        assertThat(sent.html()).contains("ZZ-000");
        // Sin datos de Identity no se inventa ni el motivo ni el vencimiento.
        assertThat(sent.html()).doesNotContain("Motivo").doesNotContain("es válido durante");
    }

    @Test
    void representsEveryTransferField() {
        notificationService.sendTransferCompleted(
                TransferCompletedEvent.builder()
                        .email("ana@example.test")
                        .userName("Ana")
                        .amount(new BigDecimal("150.00"))
                        .currency("PEN")
                        .date(DATE)
                        .source("Cuenta bancaria")
                        .destination("Cuenta ahorro")
                        .build());

        SentEmail sent = capture();
        assertThat(sent.subject()).isEqualTo("Transferencia completada");
        assertThat(sent.html()).contains("Transferencia completada");
        assertThat(sent.html()).contains("150,00 PEN");
        assertThat(sent.html()).contains("06/09/2026 17:00");
        assertThat(sent.html()).contains("Cuenta bancaria").contains("Cuenta ahorro");
    }

    @Test
    void buildsTheReviewMessageWithTheReasonFraudSends() {
        notificationService.sendSuspiciousTransfer(
                SuspiciousTransferEmailRequest.builder()
                        .email("ana@example.test")
                        .amount(new BigDecimal("5000.00"))
                        .currency("PEN")
                        .date(DATE)
                        .source("Cuenta bancaria")
                        .destination("Cuenta destino")
                        .reason("Operación inusual")
                        .build());

        SentEmail sent = capture();
        assertThat(sent.subject()).isEqualTo("Operación en revisión");
        assertThat(sent.html()).contains("Operación en revisión");
        assertThat(sent.html())
                .contains("Recibirás información adicional cuando exista un resultado");
        assertThat(sent.html()).contains("Motivo informado").contains("Operación inusual");
        assertThat(sent.html()).contains("5.000,00 PEN");
    }

    @Test
    void appliesNoFraudRulesOfItsOwn() {
        // Un importe pequeño marcado como sospechoso se comunica igual: la decision es de Fraud
        // Service.
        notificationService.sendSuspiciousTransfer(
                SuspiciousTransferEmailRequest.builder()
                        .email("ana@example.test")
                        .amount(new BigDecimal("10.00"))
                        .currency("PEN")
                        .date(DATE)
                        .source("Cuenta bancaria")
                        .destination("Cuenta destino")
                        .build());

        SentEmail sent = capture();
        assertThat(sent.html()).contains("Operación en revisión").contains("10,00 PEN");
        // Sin motivo de Fraud, no se inventa ninguno.
        assertThat(sent.html()).doesNotContain("Motivo informado");
    }

    @Test
    void showsBothAccountStatusesExactlyAsTheyArrive() {
        notificationService.sendAccountStatusChanged(
                AccountStatusChangedEvent.builder()
                        .email("ana@example.test")
                        .userName("Ana")
                        .previousStatus("ACTIVE")
                        .newStatus("INACTIVE")
                        .date(DATE)
                        .reason("Solicitud del titular")
                        .build());

        SentEmail sent = capture();
        assertThat(sent.subject()).isEqualTo("El estado de tu cuenta cambió");
        assertThat(sent.html()).contains("INACTIVE").contains("Estado anterior: ACTIVE");
        assertThat(sent.html()).contains("06/09/2026 17:00");
        assertThat(sent.html()).contains("Motivo informado").contains("Solicitud del titular");
        // Los estados salen sin traducir ni validar la transicion: eso es de Account Service.
        assertThat(sent.html()).doesNotContain("{{");
    }

    @Test
    void omitsThePreviousStatusWhenTheAccountHasJustBeenOpened() {
        notificationService.sendAccountStatusChanged(
                AccountStatusChangedEvent.builder()
                        .email("ana@example.test")
                        .newStatus("ACTIVE")
                        .date(DATE)
                        .build());

        SentEmail sent = capture();
        assertThat(sent.html()).contains("ACTIVE");
        assertThat(sent.html()).doesNotContain("Estado anterior");
        assertThat(sent.html()).doesNotContain("Motivo informado");
    }

    @Test
    void showsTheReviewResultItReceives() {
        notificationService.sendFraudResult(
                FraudResultEmailRequest.builder()
                        .email("ana@example.test")
                        .amount(new BigDecimal("5000.00"))
                        .currency("PEN")
                        .date(DATE)
                        .fraudResult("CONFIRMED")
                        .reason("Operación confirmada como sospechosa")
                        .build());

        SentEmail sent = capture();
        assertThat(sent.subject()).isEqualTo("Resultado de la revisión de tu operación");
        assertThat(sent.html()).contains("CONFIRMED");
        assertThat(sent.html()).contains("Operación confirmada como sospechosa");
        assertThat(sent.html()).contains("5.000,00 PEN").contains("06/09/2026 17:00");
        // El resultado se muestra tal cual, sin que el servicio lo traduzca ni lo clasifique.
        assertThat(sent.html()).doesNotContain("{{");
    }
}
