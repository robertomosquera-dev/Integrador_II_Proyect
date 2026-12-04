package com.bup.notification.controller;

import com.bup.notification.dto.ErrorResponse;
import com.bup.notification.dto.FraudResultEmailRequest;
import com.bup.notification.dto.NotificationResponse;
import com.bup.notification.dto.SuspiciousTransferEmailRequest;
import com.bup.notification.dto.VerificationCodeEmailRequest;
import com.bup.notification.dto.WelcomeEmailRequest;
import com.bup.notification.service.NotificationService;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;

import jakarta.validation.Valid;

import lombok.RequiredArgsConstructor;

import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Entrada temporal para probar los correos a mano.
 *
 * <p>Cada endpoint simula un evento que mas adelante llegara por Kafka. La logica de envio vive en
 * {@link NotificationService}, asi que el futuro consumidor la reutilizara sin cambios.
 */
@org.springframework.context.annotation.Profile("dev")
@org.springframework.boot.autoconfigure.condition.ConditionalOnProperty(
        name = "notification.manual.enabled",
        havingValue = "true")
@io.swagger.v3.oas.annotations.Hidden
@RestController
@RequestMapping("/notifications")
@RequiredArgsConstructor
@Tag(name = "Notificaciones", description = "Envio de los correos de la plataforma")
@ApiResponses({
    @ApiResponse(responseCode = "200", description = "El correo se entrego al proveedor de envio"),
    @ApiResponse(
            responseCode = "400",
            description = "La peticion no cumple el contrato",
            content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
    @ApiResponse(
            responseCode = "502",
            description = "El proveedor de correo rechazo el envio",
            content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
})
public class NotificationController {

    private final NotificationService notificationService;

    @Operation(
            summary = "Correo de bienvenida",
            description =
                    """
Simula el evento de registro de Identity Service.

El nombre de la plataforma no viaja en la peticion: sale de la configuracion del \
servicio.""")
    @PostMapping("/welcome")
    public NotificationResponse welcome(@Valid @RequestBody WelcomeEmailRequest request) {
        notificationService.sendWelcome(request);
        return NotificationResponse.sent();
    }

    @Operation(
            summary = "Correo con el codigo de verificacion",
            description =
                    """
Simula el evento con el codigo que genera Identity Service.

El codigo se coloca en la plantilla tal cual llega: este servicio no lo genera, \
no lo valida, no lo almacena y no decide su vencimiento.""")
    @PostMapping("/verification-code")
    public NotificationResponse verificationCode(
            @Valid @RequestBody VerificationCodeEmailRequest request) {
        notificationService.sendVerificationCode(request);
        return NotificationResponse.sent();
    }

    @Operation(
            summary = "Correo de operacion en revision",
            description =
                    """
                    Simula el evento de una operacion que Fraud Service ya marco como sospechosa.

                    La clasificacion llega tomada; aqui no se evalua ninguna regla de fraude.""")
    @PostMapping("/suspicious-transfer")
    public NotificationResponse suspiciousTransfer(
            @Valid @RequestBody SuspiciousTransferEmailRequest request) {
        notificationService.sendSuspiciousTransfer(request);
        return NotificationResponse.sent();
    }

    @Operation(
            summary = "Correo con el resultado de la revision",
            description =
                    """
                    Simula el evento con el resultado final de la revision de Fraud Service.

                    El resultado se muestra tal cual llega: este servicio no lo interpreta ni lo \
                    decide.""")
    @PostMapping("/fraud-result")
    public NotificationResponse fraudResult(@Valid @RequestBody FraudResultEmailRequest request) {
        notificationService.sendFraudResult(request);
        return NotificationResponse.sent();
    }
}
