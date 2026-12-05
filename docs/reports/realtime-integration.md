# Informe de integración en tiempo real

Verificado en host y en Docker Compose el 5 de diciembre de 2026.

## Entrega

Account publica `PRODUCT_MOVEMENT_CREATED` v1 después de confirmar el ledger y distribuye las novedades a las sesiones del titular. Notification persiste su bandeja personal y envía avisos nuevos a las sesiones autorizadas. El panel administrativo observa el producto seleccionado y conserva el saldo que consulta por HTTP. Gateway expone ambos handshakes con su proxy MVC y las dos operaciones HTTP de bandeja.

Los contratos de desarrollo están en [la especificación](../specs/realtime-movements-notifications.md). El contrato implementado, los ejemplos de frames y JSON, y la guía para Android están en [la guía de integración](../contracts/realtime-movements-notifications.md).

| Migración | Cambio aplicado |
|---|---|
| Account `V7__movement_outbox_topic.sql` | Amplía el conjunto de topics aceptados por el outbox. Las escrituras del ledger y sus eventos comparten transacción. |
| Notification `V4__personal_notification_inbox.sql` | Crea `user_notification` con clave lógica única e índice para paginar por titular y fecha. |

## Reproducción

Usar JDK 25 para Gateway, Transaction y el runner. Los modos siguientes usan PostgreSQL 16 y Kafka 3.7.0 aislados. Para `compose`, `ACCOUNT_E2E_FACE` y `ACCOUNT_E2E_LIVE_VIDEO` indican material biométrico de prueba autorizado fuera de las imágenes. El runner reutiliza el intérprete de prueba de `user_service/.venv`, Firefox y geckodriver. Si están fuera del PATH, `ACCOUNT_E2E_FIREFOX` y `ACCOUNT_E2E_GECKODRIVER` indican sus ejecutables.

```bash
docker compose config --quiet
(cd account && ./mvnw -o verify)
(cd notification && ./mvnw -o verify)
(cd gateway && ./mvnw -o verify)
node --test gateway/src/test/js/*.mjs
./scripts/account-e2e.sh transaction
./scripts/account-e2e.sh compose
```

Si Maven todavía no tiene las dependencias en su caché, ejecuta sin `-o`. `compose` arrancó con un proyecto de nombre aleatorio, volúmenes propios y un servidor HTTP simulado en la frontera de Resend.

## Verificación

| Comando | Resultado |
|---|---|
| `docker compose config --quiet` | Aprobado. |
| Account `./mvnw -o verify` | 184 unitarias y 93 integraciones aprobadas. Se aplicó Flyway V7. Las fallas inyectadas prueban que un rollback revierte tanto el asiento como su evento de outbox. |
| Gateway `./mvnw -o verify` | 19 pruebas aprobadas, incluida la regresión HTTP/1.1 y multipart, y la ejecución de las pruebas Node desde Maven. |
| Notification `./mvnw -o verify` | 74 unitarias y 15 integraciones aprobadas. Se omitió la prueba opt-in de Resend real. Se aplicó Flyway V4 y se verificaron deduplicación, paginación, aislamiento y lectura idempotente en PostgreSQL. |
| `node --test gateway/src/test/js/*.mjs` | 10 aprobadas. Incluye solapamiento entre HTTP y eventos, replays, recuperación paginada y descarte de respuestas de saldo antiguas. |
| `./scripts/account-e2e.sh transaction` | Aprobado con Gateway, Account y Transaction en el host y Kafka y PostgreSQL en Testcontainers. Ambos titulares abrieron STOMP antes de transferir. Se comprobó el abono, el débito/crédito aislado y que el replay HTTP no produjo otro movimiento. |
| `./scripts/account-e2e.sh compose` | Aprobado en la ejecución final, 1 escenario sin fallos en 5 min 8 s de Maven. Incluye Firefox, los dos canales STOMP, replay Kafka y reinicio con datos persistentes. |

El recorrido Compose de plataforma aprobó con los servicios reales, dos altas de prueba y JWT emitidos por User Service. Comprobó las rutas OpenAPI, el registro multipart, la separación entre titulares, el canal administrativo, el cierre al vencer el JWT, la bandeja HTTP después de una desconexión, el replay Kafka con otro identificador de transporte, los efectos en saldos e historial y la persistencia de la bandeja después de reiniciar. El navegador también abrió el canal del producto seleccionado, recibió el recibo de la observación y mostró el abono y el saldo obtenido por HTTP. Resend se simuló en la frontera HTTP.

El desarrollo reprodujo primero la ausencia del evento de movimiento en la prueba de rollback de Account y la ausencia del módulo en Node. El primer despliegue local de la prueba integrada también detectó que el outbox requería una migración para aceptar el topic nuevo. Se corrigió una lectura de la envoltura JSON en la primera ejecución Compose.

## Límites de la verificación

Las pruebas de extremo a extremo usaron WebSocket local por Gateway. El contrato describe `wss://` para un despliegue con TLS, que queda pendiente de comprobar en un entorno con HTTPS. Se mantuvo una réplica por servidor WebSocket. La bandeja y el ledger permiten recuperar datos por HTTP durante la reconexión del cliente. La entrega en vivo requiere conexión abierta.

## Commits de implementación

- `babe2d5` Especificación contrastada con el repositorio.
- `5b02e73` Outbox y canal privado de Account.
- `d21e46f` Bandeja y canal privado de Notification.
- `25ba85d` Rutas de Gateway y configuración de Compose.
- `f907512` Cliente reutilizable y observación administrativa.
- `11c734f` Contrato de integración.
- `d071b96` Recorridos de host y Compose.
- `b108b1e` Verificación de la observación, el abono y el saldo en Firefox.
