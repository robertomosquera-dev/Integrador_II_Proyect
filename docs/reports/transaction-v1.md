# Transaction V1

**Estado final: COMPLETO.**

## Contrato público

Gateway expone las tres operaciones bajo `/api/transaction` y el documento OpenAPI en `/openapi/transaction`. Transaction valida el Bearer RS256, emisor, audiencia, expiración y claims. Las tres operaciones requieren `principal_type=user` y obtienen el propietario de `sub`.

| Ruta en Transaction | Permiso | Resultado |
|---|---|---|
| `POST /transfers` con `Idempotency-Key` | `users.update` | Nueva completada 201, pendiente 202, rechazo financiero 409. Replay 200/202/409 según el estado guardado. Clave reutilizada con otro contenido del mismo titular, 409. |
| `GET /transfers/{transferId}` | `users.read` | 200 con solicitud, estado, fechas y `operationId`. Recurso ajeno o inexistente, 404. |
| `POST /transfers/{transferId}/retry` sin cuerpo | `users.update` | Resultado 200/202/409. Reutiliza la solicitud y devuelve el resultado final si ya existe. |

La entrada exige dos números de cuenta distintos, `productAccountNumber` y `destinationAccountNumber`, ambos de 16 dígitos, `destinationCip` de 20, `amount` positivo con hasta 15 enteros y 4 decimales, y `currency=PEN`. La descripción admite 140 caracteres. La validación local devuelve 400. Account recibe los dos números, CIP, importe, Bearer y el UUID persistido de la solicitud como clave de ejecución. El `operationId` de la respuesta viene de Account.

## Persistencia y recuperación

Flyway crea las tres tablas en la base propia de Transaction y Hibernate valida el esquema. `TransferRequestEntity` conserva el UUID del titular, la referencia opcional a la operación de Account y una clave única por titular. El esquema exige la referencia en `COMPLETED`. Se compara también la descripción y se compara el importe por valor numérico.

La reserva `PENDING` y su evento se confirman antes del HTTP. Una confirmación con UUID produce `COMPLETED`. Un rechazo financiero tipado permite `REJECTED` cuando han quedado resueltos todos los intentos. Cada transición final es irreversible y atómica con su evento de outbox. Una restricción única protege cada par de solicitud y evento, `publishedAt` permanece vacío y el flujo HTTP no escribe en `processed_event`.

**Límite de recuperación.** Account conserva las ejecuciones exitosas. Si se perdió una respuesta, el reintento puede recuperar el mismo UUID. Si tras un intento incierto solo se reciben rechazos, no hay evidencia suficiente para descartar una ejecución aún en curso. El contador `unresolved_attempts` mantiene la solicitud pendiente en ese caso. Los timeouts son finitos y el reintento lo solicita el propietario.

## Evidencia

| Comprobación | Resultado |
|---|---|
| `cd Transaction && ./mvnw clean verify` | Surefire 9 y Failsafe 12 aprobadas. PostgreSQL 16 real. Incluye carreras por clave, respuesta perdida, timeout y rollback de estado al fallar el outbox después del éxito remoto. |
| `cd gateway && ./mvnw -Dtest=GatewayApplicationTests test` | 6 aprobadas. Ruta, Bearer, bloqueo interno y OpenAPI. |
| `./scripts/account-e2e.sh transaction` | 1 aprobada. Una transferencia de 250 PEN devolvió 201 y su replay devolvió 200 con el mismo resultado. GET recuperó la solicitud. Account confirmó saldos de 750 y 250 PEN, débito y crédito con el mismo `operationId`. |

Las tres verificaciones finales tuvieron cero fallos, errores y omisiones.

El smoke inicial dependía de una base local llamada `transaction` que no existía. La comprobación de arranque ahora vive en `TransferFlowIT` con Testcontainers. Durante el desarrollo las pruebas detectaron el mapeo de `char(3)`, la respuesta 403 durante el despacho de errores y la necesidad de distinguir un intento no ejecutado de uno sin confirmación.

Con Docker disponible y `JAVA_HOME` apuntando al JDK 25, ejecutar desde la raíz:

```sh
./scripts/account-e2e.sh transaction
```

El runner arranca Gateway, Transaction y Account con dos bases PostgreSQL aisladas y JWT firmados con claves de prueba. Las variables para desplegar el servicio están en [Transaction/.env.example](../../Transaction/.env.example).

## Commits de implementación y pruebas

- `0fecd8c` modelos, esquema y contrato inicial.
- `89095fe` rutas del Gateway y selector OpenAPI.
- `ec40b52` reserva concurrente, cliente Account y recuperación idempotente.
- `b3cdaee` API autenticada, validación y pruebas HTTP y PostgreSQL.
- `856144a` recorrido con tres servicios reales.
