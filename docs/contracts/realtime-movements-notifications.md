# Contratos de movimientos y notificaciones en tiempo real

## Conexión

| Canal | Desarrollo local y Docker | Despliegue con HTTPS |
|---|---|---|
| Movimientos | `ws://localhost:8080/ws/account` | `wss://<host-publico>/ws/account` |
| Bandeja personal | `ws://localhost:8080/ws/notifications` | `wss://<host-publico>/ws/notifications` |
| Consultas HTTP | `http://localhost:8080/api/…` | `https://<host-publico>/api/…` |

Las aplicaciones usan Gateway. En Docker, Gateway se conecta internamente a `ws://account:8082/ws/account` y `ws://notification:8086/ws/notifications`. En HTTPS, el punto que termina TLS debe conservar el Upgrade y el subprotocolo. Configura `REALTIME_ORIGINS` con los orígenes públicos exactos, incluido el esquema y el puerto si corresponde.

Abre un WebSocket de texto con subprotocolo `v12.stomp`. Tras el Upgrade, envía el JWT de User Service en el header del frame STOMP. El último byte del frame es NUL (`0x00`).

```text
CONNECT
accept-version:1.2
Authorization:Bearer <access_token>
heart-beat:10000,10000

<NUL>
```

Espera `CONNECTED` y luego envía `SUBSCRIBE` con un `id` único para la conexión y un `receipt`. Empieza a solicitar el snapshot cuando llegue el `RECEIPT` correspondiente. El destino de la bandeja se suscribe del mismo modo, en su propio socket.

```text
SUBSCRIBE
id:movimientos
destination:/user/queue/movements
ack:auto
receipt:sub-movimientos

<NUL>
```

| Destino | Socket y autorización | Contenido |
|---|---|---|
| `/user/queue/movements` | Account, `principal_type=user` y `users.read` | Confirmaciones de los productos propios. |
| `/user/queue/notifications` | Notification, `principal_type=user` y `users.read` | Avisos nuevos del titular. |
| `/user/queue/admin-movements` | Account, `principal_type=admin` y `admins.read` | Confirmaciones del único producto observado por esta conexión. |
| `/user/queue/admin-control` | Account, `principal_type=admin` y `admins.read` | Confirmación de observación `{"productId":"…","status":"OBSERVING"}` o `UNOBSERVED`. |

El administrador registra o retira la observación con `SEND /app/admin/products/observe` o `SEND /app/admin/products/unobserve`, body JSON `{"productId":"UUID"}` y un `receipt`. Account comprueba la existencia del producto al observarlo. El panel toma el producto del detalle del usuario seleccionado y cierra el socket anterior al cambiar de producto o salir de la vista.

Account y Notification validan el JWT mediante la clave pública RS256, issuer, audience, exp y sub UUID. Un frame prematuro, token inválido, destino ajeno, permiso insuficiente o comando fuera del contrato produce un `ERROR` genérico y cierre `1008`. Al vencer el JWT, el servidor cierra con `1008` incluso si el socket está inactivo. El cliente debe obtener una sesión válida para abrir otra conexión. El plazo predeterminado para autenticar es 5 s. El heartbeat predeterminado es 10 s, se negocia en `CONNECT` y `CONNECTED`. Cada frame tiene un límite de 16 KiB y el buffer de salida por conexión, 64 KiB. Los límites de envío del proxy y de los servicios son 5 s.

## Movimientos

Account guarda un evento `PRODUCT_MOVEMENT_CREATED` v1 por asiento confirmado, en la transacción del ledger. El relay existente publica a `account.movements.created`, con el UUID del propietario como clave Kafka. El evento interno es plano y añade `ownerUserId`. La versión pública agrupa los campos visibles bajo `data`. Un débito pertenece al titular del producto de origen y el crédito al titular del producto de destino. El abono sandbox pertenece al titular del producto abonado.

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
    "direction": "DEBIT",
    "amount": "0.0001",
    "currency": "PEN",
    "balanceAfter": "1249.9999",
    "counterpartyCip": "12345678901234567890",
    "description": null
  }
}
```

Los tipos actuales son `TRANSFER` y `SANDBOX_CREDIT`. Las direcciones son `DEBIT` y `CREDIT`. `occurredAt` es el instante UTC registrado para el evento. `amount` y `balanceAfter` son strings decimales exactos de hasta cuatro decimales. `counterpartyCip` y `description` pueden ser nulos. Para agrupar el historial con los mensajes, usa el campo `id` del asiento HTTP y `data.movementId` del evento. `operationId` correlaciona la transferencia, que puede tener dos asientos. El servidor sigue ejecutando las transferencias por HTTP a través de Transaction.

## Bandeja personal

Los movimientos confirmados generan avisos `MOVEMENT_CREDITED` o `MOVEMENT_DEBITED`, deduplicados por asiento y titular. `WELCOME` reutiliza la activación del usuario y `ACCOUNT_STATUS_CHANGED` reutiliza los cambios posteriores a la apertura de la cuenta. Notification confirma el registro antes de intentar el envío por socket. La bienvenida y los movimientos mantienen el recorrido de correo existente. La bandeja solo contiene datos de presentación y nunca usa los códigos temporales ni el HTML de correo.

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

`data.id` es el identificador de la notificación. Usa el mismo valor al deduplicar y marcar como leída. En avisos generales, `operationId` y `productId` pueden ser nulos. El cliente presenta título y mensaje como texto.

## Consultas HTTP

| Método y ruta | Respuesta |
|---|---|
| GET `/api/account/products/{productId}/history?page=0&size=20` | Historial de un producto propio. Cada fila tiene su `id` y usa el contrato monetario HTTP existente. |
| GET `/api/account/products/{productId}/movements/{operationId}` | Detalle del asiento en ese producto. |
| GET `/api/account/accounts/me/summary` | Saldo actualizado desde Account. |
| GET `/api/account/admin/users/{userId}/products/{productId}/history?page=0&size=20` | Snapshot del producto del usuario indicado. Requiere `admin` y `admins.read`. |
| GET `/api/notification/notifications/me?page=0&size=20` | Página de DTOs con la misma forma de `data` del aviso. Requiere `user` y `users.read`. Orden `createdAt DESC, id DESC`. |
| PATCH `/api/notification/notifications/{notificationId}/read` | Sin body. Requiere `user` y `users.update`. Devuelve 200 con el DTO actualizado y conserva la primera fecha de lectura si se repite. |

Las páginas devuelven `content`, `page`, `size`, `totalElements` y `totalPages`. La bandeja admite `page >= 0` y `1 <= size <= 100`. Una validación de entrada fallida devuelve 400, un JWT ausente o inválido 401 y un JWT válido sin el tipo o permiso requeridos 403. El PATCH de un aviso inexistente o ajeno devuelve 404. La documentación HTTP de Notification queda disponible internamente, fuera del selector público de Swagger. Los frames STOMP se prueban con un cliente WebSocket.

## Reconexión e integración del cliente

Mantén el socket ligado a la sesión autenticada. Cuando reconecte, suscríbete, espera el recibo y vuelve a leer por HTTP. Conserva temporalmente los eventos recibidos mientras llega HTTP. Si la aplicación mantiene varias páginas en memoria, continúa leyendo desde la primera hasta encontrar su último ID conocido o agotar los resultados. Une por ID y ordena para la presentación. Las colecciones paginadas pueden cambiar durante la lectura, por lo que la próxima sincronización parte de la página cero.

El saldo `balanceAfter` pertenece al asiento y sirve para su detalle histórico. Tras movimientos cercanos, agrupa en una sola actualización HTTP de producto o resumen. Si las peticiones se superponen, aplica solo la respuesta de la petición más reciente. Los importes WebSocket se manejan como texto decimal o decimal exacto, según la plataforma.

Este ejemplo usa el módulo servido desde Gateway. `token` devuelve el access token vigente en memoria, y `render` recibe los avisos para presentarlos como texto. Llama a la función que devuelve `watchInbox` al salir de la pantalla o cerrar sesión.

```js
import { openRealtime, readUntilKnown, snapshotStream } from '/admin/js/api/realtime.js';

export function watchInbox(token, render, showStatus) {
  let newest;
  const stream = snapshotStream(item => item.id, rows => {
    rows.sort((a, b) => Date.parse(b.createdAt) - Date.parse(a.createdAt) || b.id.localeCompare(a.id));
    newest = rows[0]?.id;
    render(rows);
  });

  return openRealtime({
    path: '/ws/notifications',
    token,
    destinations: ['/user/queue/notifications'],
    async ready() {
      const request = stream.begin();
      const rows = await readUntilKnown(async page => {
        const response = await fetch(`/api/notification/notifications/me?page=${page}&size=20`, {
          headers: { Authorization: `Bearer ${token()}` },
        });
        if (!response.ok) throw new Error(`HTTP ${response.status}`);
        return response.json();
      }, item => item.id, newest);
      stream.snapshot(request, rows);
    },
    message(destination, event) {
      if (event.eventType === 'NOTIFICATION_CREATED' && event.eventVersion === 1) stream.message(event.data);
    },
    state(status) {
      stream.begin();
      showStatus(status);
    },
  });
}
```

En Android, elige un cliente que admita WebSocket de texto con `v12.stomp` y pueda enviar headers en el frame `CONNECT`. Verifica que la implementación exponga recibos de suscripción. Asocia el socket al ciclo de vida de la sesión, guarda los IDs conocidos, usa `BigDecimal` a partir del string y combina con las consultas HTTP. Vuelve a autenticar en cada conexión. En emulador o dispositivo, utiliza la dirección de Gateway alcanzable desde ese equipo en vez de la dirección loopback del dispositivo.

## Responsabilidades y límites

| Módulo | Archivos y responsabilidades |
|---|---|
| Account | `JpaProductMovementRepositoryAdapter`, `MovementOutbox` y Flyway V7 registran el nuevo evento junto con el ledger. `MovementRealtimeListener` y `realtime/` distribuyen por titular o producto observado. `AdminMovementHistoryController` ofrece recuperación al panel. |
| Notification | Flyway V4 crea `user_notification`. `PersonalInboxListener`, `PersonalInbox` y `PersonalInboxRepository` validan hechos permitidos y persisten los avisos. `PersonalInboxSecurity`, `PersonalInboxController` y `realtime/` protegen la bandeja. |
| Gateway y panel | `application.yaml` enruta los handshakes y las dos operaciones públicas de Notification. `api/realtime.js` gestiona STOMP, recibos y reconexión. `accounts-view.js` observa el producto seleccionado y agrupa las consultas de saldo. |
| Docker | `compose.yaml` y `Services/kafka-topics.sh` configuran el topic, orígenes públicos, tiempos y conexiones por DNS interno. Notification solo monta la clave pública. |

Para el perfil local, Gateway usa `ACCOUNT_WS_URL=ws://localhost:8082`, `NOTIFICATION_WS_URL=ws://localhost:8086` y `NOTIFICATION_SERVICE_URL=http://localhost:8086` si esas variables se omiten. Dentro de Compose los valores apuntan al DNS interno. `NOTIFICATION_JWT_PUBLIC_KEY`, `NOTIFICATION_JWT_ISSUER` y `NOTIFICATION_JWT_AUDIENCE` seleccionan la clave pública y el contrato JWT compartido. `REALTIME_AUTH_TIMEOUT_MS` y `REALTIME_HEARTBEAT_MS` ajustan los tiempos de Account y Notification.

Esta versión utiliza una réplica de Account y una de Notification. Kafka y el WebSocket pueden repetir mensajes. El socket entrega novedades mientras la aplicación está conectada y la recuperación se realiza por HTTP.
