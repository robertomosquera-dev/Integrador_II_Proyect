# Movimientos y notificaciones en tiempo real

**Estado: propuesta de implementación, no informe de cambios ejecutados.**

Este documento fija el alcance y los contratos propuestos para Codex. Deben contrastarse con el repositorio real. Al terminar, Codex debe documentar los contratos efectivamente implementados y las pruebas realizadas; cualquier diferencia debe explicarse.

## 1. Objetivo y alcance

- Actualizar los movimientos de productos después de una transferencia o un abono confirmado.
- Avisar al remitente y al receptor sobre los movimientos de sus propios productos. Una transferencia entre productos del mismo usuario genera dos movimientos legítimos, uno por producto.
- Ofrecer notificaciones dentro de la aplicación, además del correo existente.
- Permitir carga inicial, reconexión y recuperación mediante consultas HTTP autenticadas.
- Conservar Gateway como entrada pública y reutilizar JWT, Kafka, outbox y Docker Compose existentes.

La consulta HTTP del historial se conserva. La adaptación a tiempo real consiste en añadir un canal de novedades, no en quitar el mecanismo de consulta y recuperación.

Fuera del alcance: nuevas reglas financieras, transferencias por WebSocket, push con la aplicación cerrada, SMS, otro microservicio, otro broker STOMP externo y despliegue con múltiples réplicas.

## 2. Responsabilidades

| Componente | Responsabilidad |
|---|---|
| User Service | Emisión del JWT; no decide ni publica movimientos financieros. |
| Transaction | Coordina la transferencia HTTP existente; no publica otro aviso de dinero movido. |
| Account | Persiste ledger y outbox atómicamente; produce novedades de cada movimiento y sirve su canal WebSocket. |
| Notification | Conserva el correo; mantiene una bandeja interna de avisos seguros y sirve su canal WebSocket. |
| Gateway | Proxy WebSocket y HTTP hacia los servicios correctos. |
| Cliente | Autentica, se suscribe, carga datos iniciales, deduplica y recupera tras reconectar. |

El fallo de un socket nunca revierte un movimiento financiero ni crea otra transferencia.

## 3. Transporte

**Protocolo propuesto:** STOMP 1.2 sobre WebSocket nativo, sin SockJS salvo necesidad comprobada.

| Canal | URL pública local | Servicio destino | Suscripción del usuario |
|---|---|---|---|
| Movimientos | `ws://localhost:8080/ws/account` | Account | `/user/queue/movements` |
| Notificaciones | `ws://localhost:8080/ws/notifications` | Notification | `/user/queue/notifications` |

Con acceso HTTPS se utiliza `wss://` y el mismo host público. El cliente no utiliza nombres DNS Docker ni puertos internos.

El navegador crea la URL a partir del origen del Gateway. El cliente Android utiliza el mismo contrato STOMP; un cliente WebSocket sin STOMP no es suficiente.

El prefijo `/user/` identifica destinos privados gestionados por el servidor. El cliente no incluye un userId ajeno en la suscripción.

## 4. Autenticación y autorización

El primer mensaje STOMP `CONNECT` incluye:

```text
Authorization:Bearer <access_token>
accept-version:1.2
heart-beat:10000,10000
```

La biblioteca STOMP construye el frame completo. Los valores de heartbeat se negocian y deben ser configurables.

El servicio propietario del socket valida el JWT con la misma política que sus APIs: RS256, issuer, audience, expiración, sub UUID, principal_type y permisos. Notification recibe únicamente la clave pública necesaria; la privada permanece en User Service.

El handshake HTTP puede permitir la negociación en esas rutas exactas porque el navegador no permite añadir libremente Authorization al constructor WebSocket. Eso no autoriza el canal: antes de autenticar CONNECT no se admiten suscripciones ni datos. Cerrar conexiones que no completen la autenticación dentro de un plazo finito, propuesto en cinco segundos.

Reglas:

- Solo `principal_type=user` con el permiso de lectura existente se suscribe a los canales personales.
- El principal procede del JWT validado, nunca del payload, una query o un header de identidad del cliente.
- Una identidad de administrador no equivale a un usuario con el mismo UUID. Utilizar un nombre de principal inequívoco por tipo e identificador.
- Rechazar suscripciones a destinos globales o a destinos privados construidos manualmente para otros usuarios.
- Rechazar comandos de negocio no definidos y cualquier intento de ejecutar transferencias por STOMP.
- Comprobar expiración durante la conexión y cerrar al vencer. En la reconexión se requiere un token vigente.
- No utilizar tokens en query strings, logs, ejemplos guardados o mensajes de error.
- Configurar orígenes explícitos para el entorno local y Docker; sin comodín global.
- Resolver expresamente las reglas CSRF del canal STOMP conforme al patrón JWT, sin abrir las APIs HTTP.

La validación STOMP de Account/Notification es obligatoria: el proxy del Gateway no analiza ni autoriza cada frame de una conexión ya establecida.

## 5. Evento de movimiento

**Topic propuesto:** `account.movements.created`.

**Tipo:** `PRODUCT_MOVEMENT_CREATED`, versión 1. Un evento por movimiento persistido, también para el abono de desarrollo existente.

Campos internos mínimos:

| Campo | Tipo | Uso |
|---|---|---|
| eventId | UUID | Identidad estable del evento de outbox. |
| eventType | string | PRODUCT_MOVEMENT_CREATED. |
| eventVersion | integer | 1. |
| occurredAt | ISO 8601 con offset | Fecha del hecho confirmado. |
| ownerUserId | UUID | Enrutamiento privado, no aceptado del cliente. |
| productId | UUID | Producto cuyo ledger cambió. |
| movementId | UUID | Identificador del registro del ledger. |
| operationId | UUID | Correlación de la operación. |
| operationType | enum existente | Tipo real del movimiento. |
| direction | DEBIT o CREDIT | Perspectiva del producto. |
| amount | decimal en string | Importe exacto hasta cuatro decimales. |
| currency | string | Moneda del producto. |
| balanceAfter | decimal en string | Saldo histórico posterior a este movimiento. |
| counterpartyCip | string o null | Dato ya disponible y permitido en el historial. |
| description | string o null | Descripción existente. |

Account obtiene el propietario de cada producto desde su propio modelo. Un movimiento de crédito no se atribuye al remitente por utilizar su JWT; pertenece al titular del producto receptor.

La creación de estos eventos ocurre en la misma transacción que el ledger. El relay los publica solo después del commit. Un rollback no deja novedades financieras publicables.

Reutilizar el outbox existente. No introducir una segunda escritura financiera ni publicar desde el controller. No cambiar la semántica de los topics de correo existentes.

Account consume este topic para el fanout WebSocket. Notification puede consumirlo en un grupo diferente para crear avisos dentro de la aplicación, sin generar otro correo financiero.

## 6. Mensaje público de movimiento

Payload JSON de un frame STOMP `MESSAGE` recibido en `/user/queue/movements`:

```json
{
  "eventId": "8298ace9-61e4-4d21-9749-adb7e3f8f7df",
  "eventType": "PRODUCT_MOVEMENT_CREATED",
  "eventVersion": 1,
  "occurredAt": "2026-12-05T10:00:00Z",
  "data": {
    "movementId": "776948b9-ef54-4c71-909c-cf5fa56ad61d",
    "operationId": "ae988bb6-67dc-4a09-954c-8303def06e55",
    "productId": "1b1717df-7987-466f-9461-431ccfb6ab3c",
    "operationType": "TRANSFER",
    "direction": "CREDIT",
    "amount": "250.0000",
    "currency": "PEN",
    "balanceAfter": "1250.0000",
    "counterpartyCip": null,
    "description": null
  }
}
```

`operationType` se alinea con los enums reales de Account.

El payload público no incluye ownerUserId, JWT, correos ni datos de otras identidades. En la UI, balanceAfter describe ese movimiento: no debe aplicarse como saldo actual si hay eventos retrasados o desordenados. El cliente refresca el producto/resumen mediante la consulta HTTP autorizada y evita aplicar respuestas antiguas de peticiones anteriores.

## 7. Notificaciones dentro de la aplicación

La cola de correo y la bandeja de aplicación son canales diferentes. Mantener una tabla sencilla para la bandeja, sin reconstruir la cola existente.

Datos mínimos de `user_notification`:

- id UUID estable.
- user_id UUID del titular; sin foreign key a otra base.
- logical_key única para deduplicación.
- type, title y message seguros para presentación.
- operation_id y product_id opcionales.
- created_at con zona.
- read_at nullable.

El aviso financiero se deriva del movimiento confirmado y deduplica por movementId y titular, aunque Kafka repita el evento con otro identificador de transporte. Los dos movimientos de una transferencia entre productos propios pueden producir dos avisos distintos; no son duplicados del mismo movimiento.

La bienvenida y los cambios posteriores de estado pueden reutilizar los hechos ya consumidos por Notification, con una identidad lógica estable. La apertura inicial conserva la supresión de bienvenida redundante existente.

**Nunca crear avisos de bandeja ni frames con códigos de activación/cambio de dispositivo, HTML de correo o credenciales.** Los códigos continúan exclusivamente por el correo y sus validaciones actuales.

La inserción de la bandeja es durable antes de notificar por WebSocket. Si el proceso cae antes de enviar el frame, la consulta HTTP permite recuperar el aviso. Un fallo del correo no impide consultar la notificación de aplicación; la bandeja no se presenta como confirmación de recepción del email.

Payload propuesto de `/user/queue/notifications`:

```json
{
  "eventId": "0378776a-cb14-4407-9b9a-43f3958ebc1d",
  "eventType": "NOTIFICATION_CREATED",
  "eventVersion": 1,
  "occurredAt": "2026-12-05T10:00:01Z",
  "data": {
    "id": "0378776a-cb14-4407-9b9a-43f3958ebc1d",
    "type": "MOVEMENT_CREDITED",
    "title": "Movimiento recibido",
    "message": "Se confirmó un abono de PEN 250.0000 en tu producto.",
    "operationId": "ae988bb6-67dc-4a09-954c-8303def06e55",
    "productId": "1b1717df-7987-466f-9461-431ccfb6ab3c",
    "createdAt": "2026-12-05T10:00:01Z",
    "readAt": null
  }
}
```

## 8. Consultas HTTP de recuperación

| Método y ruta pública | Función |
|---|---|
| GET /api/account/products/{productId}/history | Historial paginado existente, sin cambios incompatibles. |
| GET /api/account/products/{productId}/movements/{operationId} | Detalle existente. |
| GET /api/account/accounts/me/summary | Resumen actual existente. |
| GET /api/notification/notifications/me?page=0&size=20 | Bandeja personal, orden createdAt DESC/id DESC; size entre 1 y 100. |
| PATCH /api/notification/notifications/{notificationId}/read | Marcar una notificación propia como leída; operación idempotente; 200 con el DTO actualizado. |

Las nuevas consultas de Notification requieren JWT y el permiso de lectura personal actual; marcar como leída usa el permiso de escritura personal actual. Reutilizar nombres reales del catálogo y no añadir roles o permisos implícitos.

Un aviso inexistente o ajeno devuelve 404. Sin token válido: 401. Sin tipo/permiso: 403. Los DTO de bandeja nunca exponen payloads internos ni contenido de la cola de correo.

Gateway debe sustituir el bloqueo global de Notification únicamente por estas excepciones de lectura/estado personal y el handshake WebSocket. Todo envío manual, documentación operativa y consulta interna permanece bloqueado externamente.

## 9. Consumidores y reconexión

Procedimiento del cliente:

1. Abrir conexión y enviar CONNECT con JWT vigente.
2. Esperar CONNECTED.
3. Suscribirse al destino privado y esperar receipt de la suscripción.
4. Guardar temporalmente los mensajes entrantes mientras carga el historial/bandeja HTTP.
5. Unir snapshot y mensajes por movementId o notificationId, sin duplicarlos.
6. Ante un movimiento, refrescar saldo/resumen con HTTP. Agrupar refrescos próximos para evitar peticiones por cada frame y descartar respuestas obsoletas.
7. Tras desconexión, reconectar con backoff limitado y repetir la sincronización. Eliminar suscripciones viejas y no abrir conexiones duplicadas.
8. Al cerrar sesión o vencer el JWT, cerrar sockets y limpiar el estado del cliente.

No hay replay durable propio de WebSocket ni garantía de exactamente una vez. HTTP y la base son la fuente de recuperación; Kafka es transporte interno. Una repetición de eventos nunca vuelve a ejecutar la transferencia.

La notificación en tiempo real funciona mientras existe conexión. Para avisos con la app completamente cerrada haría falta push; no se implementa en este bloque.

## 10. Panel administrativo

Una suscripción personal no autoriza al administrador a recibir movimientos de cualquier usuario.

Si la vista de detalle administrativa necesita actualizaciones de un producto ajeno, implementar una observación administrativa explícita y limitada al producto seleccionado, con el mismo permiso que la consulta administrativa existente. Propuesta:

- SEND `/app/admin/products/observe` con `{ "productId": "UUID" }`.
- SEND `/app/admin/products/unobserve` con el mismo identificador.
- Respuestas de control en `/user/queue/admin-control`.
- Novedades autorizadas en `/user/queue/admin-movements`.

El servidor comprueba principal_type=admin y el permiso real, registra el alcance por sesión y lo elimina al desconectar o vencer el token. Un usuario normal no puede ejecutar esos comandos. No crear una suscripción global a todas las cuentas ni permitir publicaciones arbitrarias del cliente.

Codex debe confirmar en el documento final si este canal fue necesario para el frontend existente y fijar el contrato efectivamente implementado.

## 11. Configuración y límites

- Verificar la versión instalada de Gateway MVC antes de usar sus capacidades WebSocket. La documentación consultada describe Gateway 5.1.0; no es una autorización para actualizar versiones automáticamente.
- Preservar Upgrade/Connection y el subprotocolo STOMP en las rutas WebSocket. El arreglo h2c de las rutas HTTP no debe eliminar indiscriminadamente la negociación WebSocket ni regresionar el multipart.
- Configurar heartbeat, timeout de autenticación, tamaño máximo de frame, límites de cola y cierre de clientes lentos.
- Actualizar los perfiles dev/Docker y el Compose existente, sin puertos públicos adicionales al Gateway.
- Una sola réplica de cada servidor WebSocket en esta primera versión. El broker simple y un consumer group repartido no garantizan fanout a sesiones de varias réplicas; no declarar soporte horizontal sin resolverlo y probarlo.
- No añadir Redis, RabbitMQ, SockJS o otro servicio por anticipación.

## 12. Pruebas y evidencia exigida

Estructura existente: unit/, integration/, config/, provider/. PostgreSQL y Kafka reales con Testcontainers en las integraciones relevantes.

Casos mínimos:

1. Movimiento confirmado llega al socket del propietario correcto; se comprueba débito, crédito y abono de desarrollo.
2. Rollback no genera novedades financieras.
3. Replay HTTP/Kafka no duplica filas de bandeja ni elementos del cliente.
4. Usuarios A y B no reciben datos ajenos; suscripciones falsificadas, usuario sin permiso y comandos no definidos se rechazan.
5. CONNECT inválido/expirado se rechaza; vencimiento durante la sesión cierra el canal sin seguir enviando información.
6. Reconexión recupera movimientos y avisos perdidos mediante HTTP, también durante el solapamiento snapshot/eventos.
7. Eventos desordenados no hacen retroceder el saldo mostrado.
8. No se transmiten códigos, HTML privado ni credenciales por WebSocket o bandeja.
9. Un fallo de socket/correo no revierte dinero ni el aviso persistente.
10. Ruta WebSocket real a través de Gateway y Compose; sin simular el proxy, el ledger o Kafka.
11. Canales administrativos, si se implementan, respetan tipo, permiso y alcance por sesión.

Reutilizar scripts/account-e2e.sh y AccountUserSystem. No construir otro runner. Las pruebas automáticas conservan Resend simulado y recursos biométricos locales fuera de Git/imágenes.

## 13. Documentos de cierre que debe generar Codex

- `docs/contracts/realtime-movements-notifications.md`: contratos implementados, conexión STOMP, ejemplos de cliente web/Android, rutas HTTP, errores, permisos, reconexión y límites.
- `docs/reports/realtime-integration.md`: archivos y migraciones modificados, compatibilidad, comandos ejecutados, resultados reales, commits y bloqueos.

La documentación HTTP de Notification debe exponer solo el grupo público seguro de bandeja si se incorpora al Gateway. Mantener ocultos los endpoints de envío y operación interna. Swagger/OpenAPI documenta HTTP; el protocolo STOMP y sus destinos se documentan explícitamente en Markdown, sin afirmar que Try it out abre ese socket.

No marcar esta propuesta como implementada antes de que el código y la evidencia existan.

## 14. Referencias oficiales consultadas

- Spring Cloud Gateway MVC, proxy WebSocket: https://docs.spring.io/spring-cloud-gateway/reference/spring-cloud-gateway-server-webmvc/websockets.html
- Spring Framework, autenticación STOMP con tokens: https://docs.spring.io/spring-framework/reference/web/websocket/stomp/authentication-token-based.html
- Spring Framework, destinos privados por usuario: https://docs.spring.io/spring-framework/reference/web/websocket/stomp/user-destination.html

## Decisiones tras contrastar el repositorio

- Gateway resuelve Spring Cloud Gateway Server Web MVC 5.1.0. Sus rutas WebSocket usan el proxy nativo con el starter WebSocket; las rutas HTTP conservan el cliente HTTP/1.1.
- Los permisos existentes son `users.read` para ambos destinos personales y lectura de bandeja, `users.update` para marcar avisos. El panel existente requiere observación del producto seleccionado con `admins.read`. La observación permite un producto por sesión.
- El adaptador STOMP 1.2 usa los codecs de Spring y un conjunto cerrado de comandos. Emite receipt después de registrar la suscripción. El canal exige JWT en CONNECT, orígenes explícitos y autenticación sin cookie ni sesión HTTP.
- `PRODUCT_MOVEMENT_CREATED` conserva `operationType` de Account, actualmente las cadenas `TRANSFER` y `SANDBOX_CREDIT`. Se registra junto al ledger en el outbox existente.
- La bandeja de Notification devuelve una página con `content`, `page`, `size`, `totalElements` y `totalPages`. Los listeners de correo conservan sus reglas y la bandeja solo incorpora hechos validados permitidos.
