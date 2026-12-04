package com.bup.notification.dto;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * Respuesta de los endpoints de notificacion. Deliberadamente no expone nada del proveedor de
 * envio: ni identificadores de Resend ni su respuesta.
 */
@Schema(description = "Confirmacion de la notificacion enviada")
public record NotificationResponse(
        @Schema(example = "Notificación enviada correctamente") String message) {

    public static NotificationResponse sent() {
        return new NotificationResponse("Notificación enviada correctamente");
    }
}
