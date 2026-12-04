package com.bup.notification.template;

/**
 * Plantillas de correo disponibles, una por tipo de notificacion, con su asunto.
 *
 * <p>La ruta apunta al recurso de classpath {@code templates/<path>.mustache}. El asunto admite
 * {@code {{platformName}}} para no repetir el nombre de la plataforma en cada sitio. Cuando Kafka
 * sustituya a los endpoints, cada evento seguira eligiendo aqui la plantilla que le corresponde.
 */
public enum EmailTemplate {

    /** Registro completado en Identity Service. */
    WELCOME("email/welcome", "Te damos la bienvenida a {{platformName}}"),

    /** Codigo de verificacion generado por Identity Service. */
    VERIFICATION_CODE("email/verification-code", "Tu código de verificación"),

    /** Transferencia ejecutada correctamente. */
    TRANSFER_COMPLETED("email/transfer-completed", "Transferencia completada"),

    /** Operacion marcada como sospechosa por Fraud Service y pendiente de revision. */
    TRANSFER_UNDER_REVIEW("email/transfer-under-review", "Operación en revisión"),

    /** Resultado final de la revision publicado por Fraud Service. */
    FRAUD_REVIEW_RESULT("email/fraud-review-result", "Resultado de la revisión de tu operación"),

    /** Cambio de estado de la cuenta publicado por Account Service. */
    ACCOUNT_STATUS_CHANGED("email/account-status-changed", "El estado de tu cuenta cambió");

    private final String path;
    private final String subject;

    EmailTemplate(String path, String subject) {
        this.path = path;
        this.subject = subject;
    }

    public String path() {
        return path;
    }

    public String subject() {
        return subject;
    }
}
