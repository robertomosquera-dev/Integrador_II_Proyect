package com.bup.notification.service;

import com.bup.notification.client.EmailService;
import com.bup.notification.dto.AccountStatusChangedEvent;
import com.bup.notification.dto.FraudResultEmailRequest;
import com.bup.notification.dto.SuspiciousTransferEmailRequest;
import com.bup.notification.dto.TransferCompletedEvent;
import com.bup.notification.dto.VerificationCodeEmailRequest;
import com.bup.notification.dto.WelcomeEmailRequest;
import com.bup.notification.template.EmailTemplate;
import com.bup.notification.template.EmailTemplateRenderer;

import lombok.RequiredArgsConstructor;

import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.text.NumberFormat;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Casos de uso de notificacion: elige la plantilla, prepara sus variables y delega el envio.
 *
 * <p>Cada metodo recibe los datos del evento, no la peticion HTTP, de modo que cuando Kafka
 * sustituya a los endpoints baste con que el consumidor llame a estos mismos metodos.
 *
 * <p>No hay ninguna regla de negocio aqui: ni se genera o valida el codigo de verificacion, ni se
 * decide si una operacion es sospechosa, ni se interpreta el resultado de una revision. Todo eso
 * pertenece a Identity, Transaction y Fraud.
 */
@Service
@RequiredArgsConstructor
public class NotificationService {

    private static final Locale LOCALE = Locale.forLanguageTag("es");
    private static final DateTimeFormatter DATE_FORMAT =
            DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm");

    private final EmailTemplateRenderer renderer;
    private final EmailService emailService;

    @org.springframework.beans.factory.annotation.Value("${notification.legacy-zone:America/Lima}")
    private String legacyZone = "America/Lima";

    public void sendWelcome(WelcomeEmailRequest request) {
        Map<String, Object> variables = new HashMap<>();
        variables.put("userName", request.userName());

        send(request.email(), EmailTemplate.WELCOME, variables);
    }

    public void sendVerificationCode(VerificationCodeEmailRequest request) {
        Map<String, Object> variables = new HashMap<>();
        variables.put("userName", request.userName());
        variables.put("verificationCode", request.verificationCode());
        variables.put("purpose", request.purpose());
        variables.put("expiresIn", request.expiresIn());

        send(request.email(), EmailTemplate.VERIFICATION_CODE, variables);
    }

    public void sendTransferCompleted(TransferCompletedEvent event) {
        PreparedEmail prepared = prepareTransferCompleted(event);
        emailService.sendEmail(prepared.recipient(), prepared.subject(), prepared.html());
    }

    public PreparedEmail prepareTransferCompleted(TransferCompletedEvent event) {
        Map<String, Object> variables =
                operationVariables(
                        event.userName(),
                        event.amount(),
                        event.currency(),
                        event.date(),
                        event.source(),
                        event.destination());
        return prepare(event.email(), EmailTemplate.TRANSFER_COMPLETED, variables);
    }

    public void sendSuspiciousTransfer(SuspiciousTransferEmailRequest request) {
        Map<String, Object> variables =
                operationVariables(
                        request.userName(),
                        request.amount(),
                        request.currency(),
                        request.date(),
                        request.source(),
                        request.destination());
        variables.put("reason", request.reason());

        send(request.email(), EmailTemplate.TRANSFER_UNDER_REVIEW, variables);
    }

    public void sendFraudResult(FraudResultEmailRequest request) {
        Map<String, Object> variables =
                operationVariables(
                        request.userName(),
                        request.amount(),
                        request.currency(),
                        request.date(),
                        request.source(),
                        request.destination());
        variables.put("fraudResult", request.fraudResult());
        variables.put("reason", request.reason());

        send(request.email(), EmailTemplate.FRAUD_REVIEW_RESULT, variables);
    }

    public void sendAccountStatusChanged(AccountStatusChangedEvent event) {
        PreparedEmail prepared = prepareAccountStatusChanged(event);
        emailService.sendEmail(prepared.recipient(), prepared.subject(), prepared.html());
    }

    public PreparedEmail prepareAccountStatusChanged(AccountStatusChangedEvent event) {
        Map<String, Object> variables = new HashMap<>();
        variables.put("userName", event.userName());
        // Los estados se copian tal cual: aqui no se traducen ni se validan transiciones.
        variables.put("previousStatus", event.previousStatus());
        variables.put("newStatus", event.newStatus());
        variables.put("date", formatDate(event.date()));
        variables.put("reason", event.reason());

        return prepare(event.email(), EmailTemplate.ACCOUNT_STATUS_CHANGED, variables);
    }

    public PreparedEmail prepareEvent(
            String payload, com.bup.notification.dto.Recipient recipient) {
        var node =
                tools.jackson.databind.json.JsonMapper.builder()
                        .enable(
                                tools.jackson.databind.DeserializationFeature
                                        .USE_BIG_DECIMAL_FOR_FLOATS)
                        .build()
                        .readTree(payload);
        Map<String, Object> values = new HashMap<>();
        values.put("userName", recipient.fullName());
        String type = node.path("eventType").asString("");
        EmailTemplate template =
                switch (type) {
                    case "USER_VERIFICATION_CODE_REQUESTED" -> EmailTemplate.VERIFICATION_CODE;
                    case "USER_ACTIVATED" -> EmailTemplate.WELCOME;
                    case "TRANSFER_COMPLETED" -> EmailTemplate.TRANSFER_COMPLETED;
                    case "ACCOUNT_STATUS_CHANGED" -> EmailTemplate.ACCOUNT_STATUS_CHANGED;
                    default -> throw new IllegalArgumentException("Unsupported notification type");
                };
        if (type.equals("USER_VERIFICATION_CODE_REQUESTED")) {
            values.put("verificationCode", node.path("code").asString());
            values.put(
                    "purpose",
                    node.path("purpose").asString().equals("ACTIVATION")
                            ? "Activación de usuario"
                            : "Cambio de dispositivo");
            values.put(
                    "expiresIn",
                    "hasta "
                            + java.time.Instant.parse(node.path("expiresAt").asString())
                                    .atZone(java.time.ZoneId.of("America/Lima"))
                                    .format(
                                            java.time.format.DateTimeFormatter.ofPattern(
                                                    "dd/MM/yyyy HH:mm:ss VV")));
        } else if (!type.equals("USER_ACTIVATED")) {
            java.time.ZonedDateTime date =
                    node.path("eventVersion").asInt() == 1
                            ? LocalDateTime.parse(node.path("date").asString())
                                    .atZone(java.time.ZoneId.of(legacyZone))
                            : java.time.Instant.parse(node.path("occurredAt").asString())
                                    .atZone(java.time.ZoneId.of("America/Lima"));
            values.put(
                    "date",
                    date.format(
                            java.time.format.DateTimeFormatter.ofPattern(
                                    "dd/MM/yyyy HH:mm:ss VV")));
            values.put(
                    "amount",
                    node.has("amount") ? formatAmount(node.path("amount").decimalValue()) : null);
            for (String field :
                    java.util.List.of(
                            "currency",
                            "source",
                            "destination",
                            "operationId",
                            "previousStatus",
                            "newStatus",
                            "reason"))
                values.put(field, node.path(field).isNull() ? null : node.path(field).asString(""));
        }
        return prepare(recipient.email(), template, values);
    }

    private void send(String to, EmailTemplate template, Map<String, ?> variables) {
        PreparedEmail prepared = prepare(to, template, variables);
        emailService.sendEmail(prepared.recipient(), prepared.subject(), prepared.html());
    }

    private PreparedEmail prepare(String to, EmailTemplate template, Map<String, ?> variables) {
        return new PreparedEmail(
                to, renderer.subject(template), renderer.render(template, variables));
    }

    /** Datos comunes a los correos de una operacion; los nulos los descarta el renderizador. */
    private static Map<String, Object> operationVariables(
            String userName,
            BigDecimal amount,
            String currency,
            LocalDateTime date,
            String source,
            String destination) {
        Map<String, Object> variables = new HashMap<>();
        variables.put("userName", userName);
        variables.put("amount", formatAmount(amount));
        variables.put("currency", currency);
        variables.put("date", formatDate(date));
        variables.put("source", source);
        variables.put("destination", destination);
        return variables;
    }

    private static String formatAmount(BigDecimal amount) {
        if (amount == null) {
            return null;
        }
        NumberFormat format = NumberFormat.getNumberInstance(LOCALE);
        format.setMinimumFractionDigits(2);
        format.setMaximumFractionDigits(4);
        return format.format(amount);
    }

    private static String formatDate(LocalDateTime date) {
        return date == null ? null : date.format(DATE_FORMAT);
    }
}
