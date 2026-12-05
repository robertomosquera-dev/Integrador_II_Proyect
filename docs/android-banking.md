# Frontend · Cuenta bancaria, productos e historial del usuario

Esta guía describe cómo construir las pantallas «Mi cuenta», «Mis productos» y «Movimientos» a partir de las APIs actuales. Usa la Base URL de Gateway del entorno y antepone `/api/account` a las rutas de Account. Todas las operaciones de esta guía se ejecutan como titular, con `Authorization: Bearer <access_token>`.

El JWT se obtiene del login o de la verificación del registro. El backend usa su identidad para comprobar la propiedad de la cuenta y los productos. Enviar otro UUID de cuenta o producto no da acceso a sus datos. [Guía general Android](android-api.md) · [Verificación del registro](android-registration-verification.md)

## 1. Flujo de pantallas

1. **Inicio de sesión o activación.** Guarda el JWT y lee `accountProvisioningStatus`. Con `READY`, carga el resumen y los productos. Con `PENDING`, la sesión sigue activa, pero el aprovisionamiento está pendiente de confirmación. Muestra ese estado y vuelve a consultar. Un login válido vuelve a intentar el aprovisionamiento en el flujo existente.
2. **Mi cuenta.** Muestra el resumen y guarda su `accountId`. Desde aquí el titular puede pausar o reactivar su cuenta y consultar el historial de estados.
3. **Mis productos.** Lista los productos, muestra su saldo y estado y abre el detalle con su `id`. El titular puede crear, renombrar y cambiar el estado de sus productos según las reglas del servidor.
4. **Movimientos.** Selecciona un producto y carga su primera página. Al tocar un movimiento, usa el `operationId` de la fila para consultar el detalle de esa operación en el mismo producto.

Para mostrar el nombre y los datos personales, usa `GET /api/user/users/me` con `users.read`. Su `status` describe al usuario. Account tiene estados separados para la cuenta y para cada producto. El historial de estados bancarios es de la cuenta, y los movimientos son por producto. La API móvil carece de una consulta de movimientos agrupados para todo el usuario.

## 2. Identificadores y tipos de red

| Dato | Origen y uso |
|---|---|
| `accountId` | UUID de `AccountSummaryResponse.accountId` o `AccountResponse.id`. Se usa en cambios de estado e historial de la cuenta. |
| `productId` | UUID de `ProductResponse.id`. Se usa en detalle, alias, estado e historial de un producto. |
| `id` de movimiento | UUID que identifica la fila. Sirve como clave de UI. |
| `operationId` | UUID que identifica la operación financiera. Se combina con `productId` para pedir el detalle. |
| `cip` y `cardNumber` | Cadenas de 20 y 16 dígitos, respectivamente. Conserva los ceros iniciales. Se usan al resolver destinos y preparar transferencias. |

Los importes de Account son números JSON. En Android léelos con `BigDecimal`. Los timestamps de estos DTO son `LocalDateTime`, sin offset en el contrato. Consérvalos como fecha y hora local del servidor hasta que exista un acuerdo explícito sobre zona horaria. Los campos de Account usan camelCase.

## 3. Cuenta bancaria

### Consultar resumen

**`GET /api/account/accounts/me/summary`** · `users.read` · `200 AccountSummaryResponse`

```json
{
  "accountId": "10000000-0000-4000-8000-000000000001",
  "status": "ACTIVE",
  "currency": "PEN",
  "totalBalance": 250.00,
  "productsCount": 2,
  "activeProductsCount": 1
}
```

El servidor calcula `totalBalance` con todos los productos de la cuenta. Puede incluir saldo de productos inactivos, así que para una transferencia consulta el saldo y estado del **producto de origen**. `productsCount` cuenta todos los productos, también los cerrados. `activeProductsCount` cuenta solo los que están `ACTIVE`.

### Apertura explícita

**`POST /api/account/accounts`** · `users.update` · sin cuerpo · `201 AccountResponse`

El alta y el login ya intentan aprovisionar la cuenta. Usa esta ruta solo si la UI ofrece una apertura explícita y confirmó que el usuario carece de cuenta. El servidor usa el JWT para crear una cuenta del titular y su producto inicial `SAVINGS` con saldo cero en PEN. Solo existe una cuenta bancaria por usuario. Una apertura duplicada puede responder `409`.

`AccountResponse` trae `id`, `userId`, `status`, `products` con objetos `ProductResponse`, `openedAt`, `closedAt` anulable, `createdAt` y `updatedAt`. Para obtener el resumen después de la apertura utiliza el GET anterior.

### Pausar o reactivar

**`PATCH /api/account/accounts/{accountId}/status`** · `users.status.update`

```json
{
  "status": "INACTIVE",
  "reason": "Pausa voluntaria"
}
```

`status` vale `INACTIVE` al pausar desde `ACTIVE`, o `ACTIVE` al reactivar desde `INACTIVE`. `reason` es obligatorio, no blanco y de hasta 255 caracteres. `200 StatusChangeResponse` trae `{"message":"Estado de la cuenta actualizado a INACTIVE"}`. Refresca el resumen para pintar el nuevo estado. Una cuenta `SUSPENDED` o `CLOSED` no ofrece esas acciones al titular.

## 4. Productos bancarios

| Acción | Endpoint | Permiso | Éxito |
|---|---|---|---|
| Listar productos propios | `GET /api/account/products` | `users.read` | `200 ProductResponse[]` |
| Consultar uno | `GET /api/account/products/{productId}` | `users.read` | `200 ProductResponse` |
| Crear | `POST /api/account/products` | `users.update` | `201 ProductResponse` |
| Cambiar alias | `PATCH /api/account/products/{productId}/alias` | `users.update` | `200 ProductResponse` |
| Cambiar estado | `PATCH /api/account/products/{productId}/status` | `users.status.update` | `200 ProductResponse` |

Ejemplo de `ProductResponse`:

```json
{
  "id": "20000000-0000-4000-8000-000000000001",
  "type": "SAVINGS",
  "alias": "Cuenta bancaria",
  "balance": 250.00,
  "currency": "PEN",
  "status": "ACTIVE",
  "cip": "00001234567890123456",
  "cardNumber": "0000123412345678"
}
```

Cuerpos de escritura, siempre con `Content-Type: application/json`:

| Acción | Cuerpo |
|---|---|
| Crear | `{"type":"CHECKING","alias":"Gastos diarios"}` |
| Cambiar alias | `{"alias":"Viajes"}` |
| Cambiar estado | `{"status":"INACTIVE"}` |

- `type` admite `SAVINGS` y `CHECKING`. `alias` es obligatorio, no blanco y de hasta 255 caracteres. La creación fija saldo inicial cero y moneda PEN. El servidor genera `cip` y `cardNumber`.
- Crear, renombrar y cambiar estado requieren cuenta bancaria `ACTIVE`. El máximo es **tres productos activos**. Reactivar un producto también está sujeto al límite.
- Transiciones del producto: `ACTIVE → INACTIVE` o `CLOSED`, `INACTIVE → ACTIVE` o `CLOSED`. El cierre es definitivo y exige saldo cero. Pide confirmación antes de cerrar. Para los cambios de estado del producto basta con `status`. El `reason` pertenece al cambio de estado de la cuenta.
- Después de crear o cambiar estado, actualiza el producto con la respuesta y refresca resumen y lista. Tras cambiar alias, actualiza la tarjeta del producto. Si una mutación queda incierta por red, consulta el estado actual antes de repetirla. Una creación repetida puede crear otro producto.

## 5. Historial de movimientos del usuario

### Cargar por producto

**`GET /api/account/products/{productId}/history?page=0&size=20`** · `users.read` · `200 PageResponse<ProductMovementResponse>`

- `page` empieza en `0`, con valor por defecto `0`. `size` por defecto `20`, rango `1..100`. El servidor ordena por `createdAt` descendente y usa `id` descendente para desempatar.
- Usa `content` para la lista. Pide la página siguiente solo si la actual es menor que `totalPages - 1`. Un historial vacío devuelve `content: []`, `totalElements: 0` y `totalPages: 0`.
- Al cambiar el producto o refrescar tras una transferencia, reinicia la página a `0`. Puedes consultar productos propios inactivos o cerrados.
- `GET /api/account/products/{productId}/movements` sigue disponible para obtener las filas como una lista sin paginación. Para la pantalla de historial usa `/history`.

Ejemplo de una página:

```json
{
  "content": [
    {
      "id": "30000000-0000-4000-8000-000000000001",
      "operationId": "40000000-0000-4000-8000-000000000001",
      "operationType": "TRANSFER",
      "direction": "CREDIT",
      "amount": 25.50,
      "balanceAfter": 250.00,
      "counterpartyCip": "00000012345678901234",
      "description": "Pago del almuerzo",
      "createdAt": "2026-12-05T13:24:10"
    }
  ],
  "page": 0,
  "size": 20,
  "totalElements": 1,
  "totalPages": 1
}
```

En la UI, `DEBIT` indica salida y `CREDIT` entrada. Aplica el signo visual según `direction`. Toma `balanceAfter` como saldo registrado tras el movimiento. `counterpartyCip` y `description` pueden ser nulos. Lee `content[].description` como el concepto escrito por el emisor, tanto para el débito como para el crédito. Usa `direction` y `operationType` para las etiquetas de la interfaz. `operationType` es una cadena de respuesta. Los valores actuales incluyen `TRANSFER` y `SANDBOX_CREDIT` para financiación de pruebas.

### Abrir el detalle

**`GET /api/account/products/{productId}/movements/{operationId}`** · `users.read` · `200 ProductMovementDetailResponse`

Devuelve los campos de la fila y agrega `productId` y `currency`. Usa el UUID del producto seleccionado y el **`operationId`** de la fila. Un `transferId` identifica la solicitud de Transaction y se consulta en `GET /api/transaction/transfers/{transferId}`. Una transferencia entre dos productos propios produce un débito en uno y un crédito en el otro con el mismo `operationId`. Si la UI reúne movimientos de varios productos, puede conservar ambas filas identificándolas por el `id` del movimiento.

El detalle devuelve el concepto en `description`. Trata `null` como ausencia de concepto, incluidos movimientos anteriores a su conservación en Account.

## 6. Historial de estados de la cuenta

**`GET /api/account/accounts/{accountId}/status-history`** · `users.read` · `200 AccountStatusHistoryResponse[]`

Lee el `accountId` del resumen. La lista se entrega del cambio más reciente al más antiguo. Este historial describe eventos de apertura, pausa, reactivación y cambios de estado, incluidos los administrativos. Cada elemento trae:

```json
{
  "id": "50000000-0000-4000-8000-000000000001",
  "previousStatus": "ACTIVE",
  "newStatus": "INACTIVE",
  "reason": "Pausa voluntaria",
  "changedBy": "60000000-0000-4000-8000-000000000001",
  "changedAt": "2026-12-05T14:18:00"
}
```

El registro de apertura puede tener `previousStatus: null`. `changedBy` es un UUID. El nombre del actor no forma parte de este DTO. La pantalla de movimientos usa la sección 5.

## 7. Enums, permisos y errores

| Campo | Valores de red |
|---|---|
| Estado de la cuenta | `ACTIVE`, `INACTIVE`, `SUSPENDED`, `CLOSED`. El titular escribe solo `ACTIVE` o `INACTIVE` al pausar o reactivar. |
| Tipo de producto | `SAVINGS`, `CHECKING` |
| Estado de producto | `ACTIVE`, `INACTIVE`, `CLOSED` |
| Dirección | `DEBIT`, `CREDIT` |
| Moneda | `PEN` |
| Aprovisionamiento de sesión | `READY`, `PENDING` |

- `401` indica que falta autenticación o el token es inválido o venció. `403` indica falta de permiso o principal distinto del requerido. Las rutas de esta guía requieren `principal_type=user`.
- En Account, `400` puede indicar validación de entrada, cuenta o producto inexistente, o movimiento que no pertenece al producto consultado. `409` puede indicar recurso ajeno, transición inválida, producto con saldo al cerrar, límite de productos activos o una cuenta duplicada.
- Los errores de negocio de Account traen `status`, `error` y `message`, con `code` cuando corresponda. Permite manejar respuestas de seguridad sin cuerpo. Evita mostrar un historial vacío cuando la consulta falló.
- Para transferencias usa Transaction detrás de Gateway y conserva la clave de idempotencia de la intención. El contrato completo de origen, destino, reintentos y destinatarios está en la [guía de transferencias para Android](android-api.md#8-transferencia-y-destinatarios).

Para probar la integración en frontend, recorre al menos la carga inicial, el producto sin movimientos, la paginación y detalle, la pausa y reactivación, un cierre rechazado por saldo, y una consulta sobre un producto que no pertenece al usuario. Contratos contrastados con el código de [AccountController](../account/src/main/java/com/bup/account/infrastructure/controller/AccountController.java), [ProductController](../account/src/main/java/com/bup/account/infrastructure/controller/ProductController.java) y la [especificación de consultas móviles](specs/account-mobile-queries.md).
