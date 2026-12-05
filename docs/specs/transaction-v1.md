# Solicitudes de transferencia V1

Transaction conserva la solicitud del usuario y Account conserva dinero y movimientos. Los modelos proceden del módulo local app-banco-backend/service/transaction. El contrato de ejecución es Account POST /transfers con Bearer, Idempotency-Key de hasta 64 caracteres y los campos: productAccountNumber y destinationAccountNumber de 16 dígitos, destinationCip de 20 y amount positivo con hasta 15 enteros y 4 decimales y description opcional de hasta 140 caracteres. Transaction exige PEN. Origen y destino deben ser diferentes. El destino puede ser de otro usuario.

| Operación | Acceso | Respuesta |
|---|---|---|
| POST /transfers | user + users.update, clave obligatoria | 201 COMPLETED nueva, 202 PENDING o 409 REJECTED. Replay devuelve 200/202/409 y nunca ejecuta. |
| GET /transfers/{transferId} | propietario + users.read | 200 con datos, estado, fechas y operationId. Recurso ajeno o ausente devuelve 404. |
| POST /transfers/{transferId}/retry | propietario + users.update | Reutiliza la solicitud guardada. 200 COMPLETED, 202 PENDING o 409 REJECTED. |

La reserva y su evento se confirman antes del HTTP. La clave de cliente es única por sub y se compara todo el contenido, incluido el valor numérico del importe. Una colisión con datos distintos devuelve 409. Account recibe siempre el UUID de la solicitud como clave. Solo un 200 con operationId confirma COMPLETED. Los rechazos financieros tipados de Account pueden confirmar REJECTED. Una respuesta ambigua, un fallo de red o un rollback de la actualización local dejan una reserva recuperable. Cada transición final y su evento comparten una transacción corta. La reserva cuenta los intentos sin resolver. Un rechazo solo cierra la solicitud cuando no queda otro intento que pudiera haber ejecutado. Durante el HTTP no se retienen conexiones ni bloqueos de la transacción local. Un resultado final es inmutable. Los eventos de Transaction describen la solicitud y quedan sin publicar.

Gateway expone /api/transaction y /openapi/transaction. Las pruebas contrastan concurrencia y rollback con PostgreSQL, respuestas ambiguas con un servidor HTTP local y ledger y replay con los tres procesos reales.

## Refactorización en capas y destinatarios recientes

Criterios de aceptación de este cambio (CDD/SDD): conservar los contratos anteriores y el paquete `com.integrador.transaction`. Controller solo invoca TransferService y resuelve el sub mediante un mecanismo central de seguridad. TransferService coordina HTTP y mapeo; TransferTransactionService contiene exclusivamente las operaciones locales con transacciones cortas entre beans. Repositorios Spring Data para lecturas, bloqueos y outbox; reserva concurrente con INSERT ON CONFLICT. Reglas de propiedad, estados e idempotencia en servicio; excepciones de aplicación traducidas en exception; OpenAPI global en config. Ninguna transacción abarca HTTP.

`GET /transfers/recipients/recent?limit=10` requiere user + users.read; no recibe userId. Limit por defecto 10, rango 1..20, fuera de rango 400. Devuelve 200 y una lista (vacía si no hay datos) de destinationCip, destinationAccountNumber, ownerFullName nullable, lastTransferAt ISO-8601 y available boolean. PostgreSQL filtra por sub y COMPLETED, agrupa por ambos identificadores, calcula MAX(completed_at), ordena fecha DESC y CIP/cuenta ASC y aplica LIMIT. Dos cuentas del mismo titular son destinos distintos. Sin tabla de contactos, caché ni agrupación del historial en Java.

Después de seleccionar la proyección se consulta una vez por destino `GET /products/destinations/{cip}` de Account con Bearer y timeouts finitos. El contrato real devuelve cip, destinationAccountNumber y ownerFullName. Solo una respuesta válida y coincidente permite available=true y nombre verificado. Ausencia, indisponibilidad, discrepancia o fallo remoto mantienen identificadores históricos y devuelven available=false y nombre null. Errores locales de programación se propagan. No se consulta User ni se reutilizan importes. El POST real de Account recibe `productAccountNumber` (nombre del DTO TransferRequest actual, correspondiente a la cuenta origen), destinationCip, destinationAccountNumber, amount y description; currency permanece local. No se cambia Account para renombrar ese campo.

Validación TDD: primero caracterización existente; pruebas rojas para enriquecimiento, discrepancia, ausencia, timeout y una consulta por destino; PostgreSQL 16 para filtro, agrupación, MAX, orden y límite; MVC para campos, rango y autenticación/propiedad. Providers puros y fixtures persistentes separados, limpieza compartida preservando Flyway. Surefire *Test sin Docker; Failsafe *IT para integraciones. Verificación final: una ejecución clean verify en Transaction y runner existente account-e2e.sh transaction extendido para recientes antes/después del replay; Gateway solo si cambia su código. Sin cambios financieros, nuevas dependencias, secretos, push ni funcionalidades adicionales.


## Concepto de transferencia

El cliente envía el concepto en `description`. Transaction conserva el texto y lo reenvía desde la solicitud persistida en cada intento, incluidos espacios y caracteres escritos por el usuario. La longitud máxima es 140 caracteres y la omisión equivale a `null`.

Account guarda el concepto en los dos asientos del mismo `operationId` usando la columna existente `account_movements.description`. Las lecturas de historial, listado y detalle lo devuelven como `description`; el evento de movimiento lo publica en `data.description`. La regla aplica también entre productos del mismo titular. Los asientos sin concepto devuelven `null`.

Transaction compara el concepto al comprobar si una clave de cliente se reutilizó con otro contenido. El replay de ejecución de Account recupera la operación original sin reescribir sus asientos. Esto permite recuperar solicitudes anteriores a este cambio cuando Account ya había confirmado y Transaction todavía esperaba la respuesta. No se rellenan conceptos históricos.
