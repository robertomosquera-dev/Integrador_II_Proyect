package com.bup.notification.exception;

/** El proveedor de correo rechazo el envio o no respondio. */
public class EmailDeliveryException extends RuntimeException {

    public EmailDeliveryException(String message, Throwable cause) {
        super(message, cause);
    }
}
