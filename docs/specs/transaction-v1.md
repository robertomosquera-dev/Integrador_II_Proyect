# Solicitudes de transferencia V1

Transaction conserva la solicitud del usuario y Account conserva dinero y movimientos. Los modelos proceden del módulo local app-banco-backend/service/transaction. El contrato de ejecución es Account POST /transfers con Bearer, Idempotency-Key de hasta 64 caracteres y cuatro campos: productAccountNumber y destinationAccountNumber de 16 dígitos, destinationCip de 20 y amount positivo con hasta 15 enteros y 4 decimales. Transaction exige PEN y admite description de hasta 140 caracteres. Origen y destino deben ser diferentes. El destino puede ser de otro usuario.

| Operación | Acceso | Respuesta |
|---|---|---|
| POST /transfers | user + users.update, clave obligatoria | 201 COMPLETED nueva, 202 PENDING o 409 REJECTED. Replay devuelve 200/202/409 y nunca ejecuta. |
| GET /transfers/{transferId} | propietario + users.read | 200 con datos, estado, fechas y operationId. Recurso ajeno o ausente devuelve 404. |
| POST /transfers/{transferId}/retry | propietario + users.update | Reutiliza la solicitud guardada. 200 COMPLETED, 202 PENDING o 409 REJECTED. |

La reserva y su evento se confirman antes del HTTP. La clave de cliente es única por sub y se compara todo el contenido, incluido el valor numérico del importe. Una colisión con datos distintos devuelve 409. Account recibe siempre el UUID de la solicitud como clave. Solo un 200 con operationId confirma COMPLETED. Los rechazos financieros tipados de Account pueden confirmar REJECTED. Una respuesta ambigua, un fallo de red o un rollback de la actualización local dejan una reserva recuperable. Cada transición final y su evento comparten una transacción corta. La reserva cuenta los intentos sin resolver. Un rechazo solo cierra la solicitud cuando no queda otro intento que pudiera haber ejecutado. Durante el HTTP no se retienen conexiones ni bloqueos de la transacción local. Un resultado final es inmutable. Los eventos de Transaction describen la solicitud y quedan sin publicar.

Gateway expone /api/transaction y /openapi/transaction. Las pruebas contrastan concurrencia y rollback con PostgreSQL, respuestas ambiguas con un servidor HTTP local y ledger y replay con los tres procesos reales.
