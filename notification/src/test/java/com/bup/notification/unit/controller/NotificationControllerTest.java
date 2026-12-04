package com.bup.notification.unit.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.bup.notification.controller.NotificationController;
import com.bup.notification.dto.FraudResultEmailRequest;
import com.bup.notification.dto.SuspiciousTransferEmailRequest;
import com.bup.notification.dto.VerificationCodeEmailRequest;
import com.bup.notification.dto.WelcomeEmailRequest;
import com.bup.notification.exception.EmailDeliveryException;
import com.bup.notification.service.NotificationService;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

/** Contratos HTTP de cada tipo de notificacion. El envio esta mockeado. */
@org.springframework.context.annotation.Import(
        com.bup.notification.config.InternalSecurityConfiguration.class)
@org.springframework.test.context.ActiveProfiles("dev")
@WebMvcTest(
        value = NotificationController.class,
        properties = {"notification.manual.enabled=true", "notification.internal-token=test-only", "resend.api-key=test-only", "resend.from.email=sender@example.test", "resend.url=http://127.0.0.1:1/emails"})
class NotificationControllerTest {

    @Autowired private MockMvc mockMvc;

    @MockitoBean private NotificationService notificationService;

    @Autowired org.springframework.web.context.WebApplicationContext context;

    @org.junit.jupiter.api.BeforeEach
    void internalAuthentication() {
        mockMvc =
                org.springframework.test.web.servlet.setup.MockMvcBuilders.webAppContextSetup(
                                context)
                        .defaultRequest(post("/").header("X-Notification-Token", "test-only"))
                        .build();
    }

    private void postAndExpectSent(String path, String body) throws Exception {
        mockMvc.perform(post(path).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.message").value("Notificación enviada correctamente"));
    }

    @Test
    void sendsTheWelcomeNotification() throws Exception {
        postAndExpectSent(
                "/notifications/welcome",
                """
                {"email": "ana@example.test", "userName": "Juan"}""");

        verify(notificationService).sendWelcome(any(WelcomeEmailRequest.class));
    }

    @Test
    void sendsTheVerificationCodeNotification() throws Exception {
        postAndExpectSent(
                "/notifications/verification-code",
                """
                {"email": "ana@example.test", "userName": "Juan", "verificationCode": "483921"}""");

        verify(notificationService).sendVerificationCode(any(VerificationCodeEmailRequest.class));
    }

    @Test
    void sendsTheSuspiciousTransferNotification() throws Exception {
        postAndExpectSent(
                "/notifications/suspicious-transfer",
                """
                {"email": "ana@example.test", "amount": 5000.00, "currency": "PEN",
                 "date": "2026-09-06T17:00:00", "source": "Cuenta bancaria",
                 "destination": "Cuenta destino", "reason": "Operación inusual"}""");

        verify(notificationService)
                .sendSuspiciousTransfer(any(SuspiciousTransferEmailRequest.class));
    }

    @Test
    void sendsTheFraudResultNotification() throws Exception {
        postAndExpectSent(
                "/notifications/fraud-result",
                """
                {"email": "ana@example.test", "amount": 5000.00, "currency": "PEN",
                 "date": "2026-09-06T17:00:00", "fraudResult": "CONFIRMED",
                 "reason": "Operación confirmada como sospechosa"}""");

        verify(notificationService).sendFraudResult(any(FraudResultEmailRequest.class));
    }

    @Test
    void rejectsAnInvalidEmail() throws Exception {
        mockMvc.perform(
                        post("/notifications/welcome")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        """
                                        {"email": "no-es-un-correo", "userName": "Juan"}"""))
                .andExpect(status().isBadRequest())
                .andExpect(
                        jsonPath("$.message")
                                .value("email: El correo del destinatario no es valido"));

        verifyNoInteractions(notificationService);
    }

    @Test
    void rejectsAnEmptyVerificationCode() throws Exception {
        mockMvc.perform(
                        post("/notifications/verification-code")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        """
{"email": "ana@example.test", "userName": "Juan", "verificationCode": "  "}"""))
                .andExpect(status().isBadRequest())
                .andExpect(
                        jsonPath("$.message")
                                .value(
                                        "verificationCode: El codigo de verificacion es"
                                            + " obligatorio"));

        verifyNoInteractions(notificationService);
    }

    @Test
    void hidesTheProviderDetailWhenTheDeliveryFails() throws Exception {
        doThrow(new EmailDeliveryException("fallo interno del proveedor", new RuntimeException()))
                .when(notificationService)
                .sendWelcome(any(WelcomeEmailRequest.class));

        mockMvc.perform(
                        post("/notifications/welcome")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        """
                                        {"email": "ana@example.test", "userName": "Juan"}"""))
                .andExpect(status().isBadGateway())
                .andExpect(
                        jsonPath("$.message")
                                .value("No se pudo enviar la notificación en este momento"));
    }

    @Test
    void rejectsMissingOrWrongServiceCredential() throws Exception {
        var unauthenticated =
                org.springframework.test.web.servlet.setup.MockMvcBuilders.webAppContextSetup(
                                context)
                        .build();
        unauthenticated
                .perform(
                        post("/notifications/welcome")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{}"))
                .andExpect(status().isUnauthorized());
        unauthenticated
                .perform(
                        post("/notifications/welcome")
                                .header("X-Notification-Token", "wrong")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{}"))
                .andExpect(status().isUnauthorized());
        verifyNoInteractions(notificationService);
    }
}
