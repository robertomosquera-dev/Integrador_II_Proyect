# Contratos de API para Android

Esta guía reúne los flujos móviles del usuario final. Las rutas incluyen el prefijo público de Gateway. Fecha de contraste con el servidor local 4 de diciembre de 2026.

## 1. Conexión, formato y sesión

| Entorno | Base URL |
|---|---|
| Herramientas en la PC que ejecuta Compose | `http://localhost:8080/` |
| Emulador oficial de Android en esa PC | `http://10.0.2.2:8080/` |

El Compose local publica Gateway en el loopback del host. Para un teléfono físico, configura una conexión de desarrollo que llegue a ese Gateway. Si el build Android bloquea HTTP, limita la excepción de tráfico claro a la configuración de depuración y al destino local. [Red del emulador](https://developer.android.com/studio/run/emulator-networking-address) · [Configuración de seguridad de red](https://developer.android.com/privacy-and-security/security-config)

- Swagger central en `/docs`. Documentos JSON en `/openapi/user`, `/openapi/account` y `/openapi/transaction`. Si importas los OpenAPI, toma en cuenta su campo `servers` para agregar `/api/user`, `/api/account` o `/api/transaction` una sola vez.
- Para JSON envía `Content-Type: application/json`. Para fotos y video usa `multipart/form-data` y deja que la librería HTTP genere el boundary. Las rutas protegidas usan `Authorization: Bearer <access_token>`. El propietario se obtiene del JWT.
- Conserva los nombres tal como aparecen en el contrato. User combina `access_token`, `mac_id` y `accountProvisioningStatus`. Account y Transaction usan generalmente camelCase.
- UUID, documento, CIP, número de cuenta y código de correo viajan como cadenas. Conserva ceros iniciales. Para dinero usa `BigDecimal` y serializa `amount` como número JSON decimal. Distingue las fechas con offset de User, los instantes de Transaction y las fechas locales sin offset de Account.
- El contrato móvil actual devuelve un access token con expiración. Al recibir `401` en una llamada protegida, solicita autenticación nuevamente. Cerrar sesión en la app implica descartar el token local. Conserva el identificador de dispositivo por separado para el siguiente login.
- Las claves internas, el material biométrico, las contraseñas, los códigos y los tokens deben quedar fuera de logs, URLs y prompts de IA. Usa ejemplos ficticios. Las APIs de administración y de Notification pertenecen a otros flujos. [Guía del panel administrativo](reports/admin-web.md)

## 2. Registro y activación con acceso automático

La [guía de verificación por código](android-registration-verification.md) detalla cómo conservar el contexto del alta, abrir sesión y recuperar el flujo en Android.

1. Captura foto y video en un dispositivo. Envía `POST /api/user/auth/register/user` sin Bearer.
2. La respuesta `201` trae el usuario en estado `inactive`. Conserva `id`, `registration_token`, `registration_expires_at` y el identificador de dispositivo mientras se completa la activación.
3. El usuario ingresa el código del correo. Verifícalo con el cuerpo JSON de la sección de activación.
4. Usa el `access_token` de la respuesta `200` para abrir la sesión directamente. Consulta el perfil y, si la cuenta está `READY`, el resumen bancario.

### Multipart de registro

| Parte | Formato |
|---|---|
| `request` | Campo de formulario de texto que contiene el JSON de abajo |
| `face` | Archivo de imagen, por ejemplo JPEG o PNG |
| `face_video` | Archivo de video MP4, H.264 o MPEG-4 |

```json
{
  "names": "Ana",
  "surnames": "Pérez",
  "email": "ana@example.com",
  "phone": "999999999",
  "mac_address": "instalacion-7d35c9d3",
  "document_type": "dni",
  "document": "00123456",
  "password": "<contraseña de ejemplo>"
}
```

`names` y `surnames` tienen de 1 a 50 caracteres, `email` es una dirección válida de hasta 100, `phone` de 1 a 20, `mac_address` de 1 a 50, `document` de 1 a 10 y `password` de 5 a 50. `document_type` admite `dni` y `passport`, con `dni` por defecto. Usa un identificador estable de la instalación como `mac_address` y envía exactamente ese valor como `mac_id` en verificación y login. El cliente omite `id`, `status` y cualquier campo fuera del contrato.

La respuesta `RegistrationResponse` contiene `UserResponse` (sección 6) y agrega:

| Campo | Significado |
|---|---|
| `registration_token` | Contexto temporal de 43 caracteres ligado al dispositivo, sin acceso a APIs protegidas |
| `registration_expires_at` | Fecha de expiración del contexto. Su vigencia inicial es de 30 minutos. |
| `accountProvisioningStatus` | `READY` o `PENDING`. Describe el aprovisionamiento bancario y es independiente de `status=inactive`. |

### Activación y reenvío

`PATCH /api/user/auth/users/{userId}/verify`, sin Bearer. Usa `RegistrationActivationRequest`:

```json
{
  "code": "12345",
  "registration_token": "<registration_token recibido en el alta>",
  "mac_id": "instalacion-7d35c9d3"
}
```

El código de activación tiene cinco dígitos como cadena y vence a los cinco minutos. `200` devuelve `UserLoginResponse`. `409` indica código o contexto incorrecto, expirado, reemplazado o consumido, o un estado incompatible. `422` indica un cuerpo inválido.

Para reenviar, llama a `POST /api/user/auth/users/{userId}/activation-code` sin cuerpo ni Bearer. `204` indica que el código nuevo se preparó para su envío y reemplaza el anterior. El contexto conserva su expiración original. El correo llega de forma asíncrona por Notification. Para recuperar una activación sin contexto, la variante legada `PATCH /api/user/auth/users/{userId}/verify?code=...` devuelve `204` sin JWT. Si la activación ya se completó y se perdió la respuesta, usa el login de credenciales.

### Contrato compartido `UserLoginResponse`

Lo usan la activación con JSON, el login por credenciales y el login facial cuando tienen éxito.

```json
{
  "access_token": "<JWT emitido por User Service>",
  "token_type": "bearer",
  "accountProvisioningStatus": "READY"
}
```

Con `READY`, muestra el resumen bancario y los productos reales. Con `PENDING`, la sesión es válida y el aprovisionamiento no está confirmado. Muestra ese estado y conserva el flujo de recuperación existente. Un login válido vuelve a intentar el aprovisionamiento. Evita crear otro usuario o inventar una cuenta. El backend asigna los permisos y valida el JWT con `sub`, `principal_type=user`, `permissions`, emisor, audiencia y expiración.

## 3. Login por credenciales

`POST /api/user/auth/login/credentials/user`, JSON sin Bearer. Usa el documento de registro.

```json
{
  "document": "00123456",
  "password": "<contraseña>",
  "mac_id": "instalacion-7d35c9d3"
}
```

| HTTP | Acción en la app |
|---|---|
| `200` | Abre sesión con `UserLoginResponse` y consulta el estado bancario. |
| `202` | Abre el flujo de cambio de dispositivo. El resultado describe un desafío y todavía carece de access token. |
| `401` | Muestra credenciales inválidas o cuenta no disponible. Si queda pendiente de correo, ofrece volver al flujo de activación que corresponda. |
| `422` | Corrige campos. `document` admite 1–10 caracteres, `password` 1–50 y `mac_id` 1–50. |
| `429` | Muestra el bloqueo temporal y evita reintentos automáticos. |

## 4. Login facial y prueba de vida

`POST /api/user/auth/login/face`, multipart sin Bearer. La UI puede llamarlo «Login con rostro». El servidor valida capturas y su prueba de vida. La autenticación biométrica local de Android por sí sola carece de un contrato para sustituir estas capturas.

| Parte | Formato |
|---|---|
| `mac_id` | Campo de texto con el identificador asociado a la cuenta |
| `face` | Archivo de imagen para comparar el rostro |
| `face_video` | Archivo MP4 para la prueba de vida |

Para ambos flujos biométricos usa un video de 1 a 10 segundos, 5 a 60 FPS, entre 8 y 600 cuadros, ancho y alto entre 64 y 1920 píxeles, y hasta 10 MiB por archivo. Encuadra un rostro visible. Usa una captura reciente autorizada. Envía los dos archivos como partes binarias.

`200` devuelve `UserLoginResponse`. `401` indica rostro, cuenta o dispositivo no aceptados para login. `403` en la prueba de vida pide una captura nueva, `413` indica archivo demasiado grande y `422` puede indicar archivos o formato inválidos. `429` indica bloqueo temporal. `503` indica que la evaluación de prueba de vida no está disponible. El flujo de dispositivo nuevo comienza con login por credenciales.

## 5. Cambio de dispositivo

El [informe de cambio de dispositivo](android-device-change.md) detalla la secuencia completa, los contratos y la recuperación en Android.

Si el login por credenciales responde `202`, conserva temporalmente su `DeviceChangeRequired`:

```json
{
  "status": "device_change_required",
  "temporary_credential": "<credencial temporal de 43 caracteres>",
  "expires_at": "2026-12-04T18:10:00Z"
}
```

| Paso | Petición sin Bearer | Respuesta |
|---|---|---|
| Solicitar correo | `POST /api/user/auth/device-change/request` con `{"temporary_credential":"…"}` | `200` con `{"status":"awaiting_verification"}` |
| Confirmar código | `POST /api/user/auth/device-change/confirm` con `{"temporary_credential":"…","code":"012345"}` | `200` con `{"status":"completed","login_required":true}` |
| Abrir sesión | Login por credenciales con el `mac_id` nuevo que originó el desafío | `200 UserLoginResponse` con el JWT de la sesión |

El desafío dura hasta diez minutos. El código de seis dígitos dura hasta cinco minutos y respeta el vencimiento del desafío. Maneja `400` por código incorrecto, `401` por credencial no válida, `409` por estado incompatible, `410` por expiración y `429` cuando se agotan los cinco intentos. El campo `development_code` puede aparecer bajo configuración exclusiva de desarrollo. La app debe obtener el código del usuario y del correo.

## 6. Perfil personal

Rutas protegidas con el JWT de usuario.

| Acción | Ruta y contrato | Permiso |
|---|---|---|
| Consultar | `GET /api/user/users/me` → `200 UserResponse` | `users.read` |
| Editar | `PATCH /api/user/users/update`, por ejemplo `{"phone":"999123456"}` → `200 UserResponse` | `users.update` |
| Cambiar estado del usuario | `PATCH /api/user/users/change-status?new_status=inactive`, sin cuerpo → `204` | `users.status.update` |

`UserResponse` contiene `id`, `names`, `surnames`, `email`, `phone`, `mac_address`, `document_type`, `document`, `status`, `created_at` y `updated_at`. Para editar envía solo `names`, `surnames` o `phone` cuando cambien. El servidor decide las transiciones de usuario. Un cambio de estado de usuario y un cambio de estado de cuenta bancaria afectan entidades distintas.

## 7. Cuenta bancaria, productos y movimientos

La [guía de cuenta, productos e historial](android-banking.md) detalla los contratos y cómo conectarlos a las pantallas del frontend.

Todas las rutas se llaman con JWT de usuario. Los GET requieren `users.read`. Los cambios de estado requieren `users.status.update`. Crear, editar alias y validar producto requieren `users.update`.

| Acción | Ruta y entrada | Respuesta |
|---|---|---|
| Inicio bancario | `GET /api/account/accounts/me/summary` | `200 AccountSummaryResponse` |
| Productos propios | `GET /api/account/products` | `200 ProductResponse[]` |
| Detalle de producto | `GET /api/account/products/{productId}` | `200 ProductResponse` |
| Crear producto | `POST /api/account/products` con `{"type":"SAVINGS","alias":"Ahorros"}` | `201 ProductResponse` |
| Cambiar alias | `PATCH /api/account/products/{productId}/alias` con `{"alias":"Viajes"}` | `200 ProductResponse` |
| Cambiar estado del producto | `PATCH /api/account/products/{productId}/status` con `{"status":"INACTIVE"}` | `200 ProductResponse` |
| Pausar/reactivar cuenta | `PATCH /api/account/accounts/{accountId}/status` con `{"status":"INACTIVE","reason":"Pausa voluntaria"}` | `200 {"message":"…"}`. El titular puede alternar entre `ACTIVE` e `INACTIVE`. |
| Historial de estados | `GET /api/account/accounts/{accountId}/status-history` | `200 AccountStatusHistoryResponse[]` |
| Historial de movimientos paginado | `GET /api/account/products/{productId}/history?page=0&size=20` | `200 PageResponse<ProductMovementResponse>` |
| Lista simple de movimientos | `GET /api/account/products/{productId}/movements` | `200 ProductMovementResponse[]` |
| Detalle de movimiento | `GET /api/account/products/{productId}/movements/{operationId}` | `200 ProductMovementDetailResponse` |
| Abrir cuenta explícitamente | `POST /api/account/accounts`, sin cuerpo | `201 AccountResponse`. Las altas normales ya intentan aprovisionarla. |

- `AccountSummaryResponse`: `accountId`, `status`, `currency`, `totalBalance`, `productsCount`, `activeProductsCount`.
- `AccountResponse`: `id`, `userId`, `status`, `products`, `openedAt`, `closedAt` (puede ser nulo), `createdAt`, `updatedAt`.
- `ProductResponse`: `id` (UUID usado como `productId`), `type`, `alias`, `balance`, `currency`, `status`, `cip` (20 dígitos), `cardNumber` (16 dígitos). El servidor fija saldo inicial cero y moneda `PEN`. Admite un máximo de tres productos activos. `alias` es obligatorio, no vacío y hasta 255 caracteres. La cuenta debe estar activa para crear o actualizar el producto.
- `AccountStatusHistoryResponse`: `id`, `previousStatus` (puede ser nulo), `newStatus`, `reason`, `changedBy`, `changedAt`. El motivo para actualizar estado es obligatorio, no vacío y hasta 255 caracteres.
- `ProductMovementResponse`: `id`, `operationId`, `operationType`, `direction`, `amount`, `balanceAfter`, `counterpartyCip`, `description`, `createdAt`. La contraparte puede faltar en movimientos sin destinatario. El detalle agrega `productId` y `currency`. Pasa `operationId` al abrir el detalle.
- El historial paginado devuelve `content`, `page`, `size`, `totalElements` y `totalPages`. La primera página es `0`, con tamaño por defecto `20` y rango de `1` a `100`. Muestra los movimientos recientes primero y representa `content: []` como historial vacío.

## 8. Transferencia y destinatarios

1. Carga los productos propios desde Account. Conserva tanto el UUID del producto como su `cardNumber`.
2. Resuelve el CIP con `GET /api/account/products/destinations/{cip}`. Devuelve `200` con `cip`, `destinationAccountNumber` y `ownerFullName`. Un destino inexistente o inactivo da `400`. Muestra el titular y solicita confirmación.
3. Para compartir un QR, llama a `GET /api/account/products/destinations/{cip}/qr` → `200 image/png`. El contenido al escanear empieza con `banking-platform:transfer:v1:` y continúa con el JSON del destino. Usa el CIP escaneado como dato de entrada y vuelve a resolverlo con la API antes de confirmar.
4. Opcionalmente valida saldo con `POST /api/account/products/valid-product` y `{"productAccountNumber":"0000123412345678","amount":25.5}`. Devuelve `200` con un booleano JSON. Esta consulta no reserva fondos.
5. Envía la operación confirmada a Transaction.

### Crear una transferencia

`POST /api/transaction/transfers` con JWT, permiso `users.update` y encabezado `Idempotency-Key` no vacío de hasta 64 caracteres. Genera un UUID por intención y guarda esa clave junto al cuerpo hasta conocer el resultado. Repite exactamente esa intención con la misma clave si se pierde la respuesta.

```json
{
  "productAccountNumber": "0000123412345678",
  "destinationCip": "00001234567890123456",
  "destinationAccountNumber": "0000987654321098",
  "amount": 25.5,
  "currency": "PEN",
  "description": "Almuerzo"
}
```

`productAccountNumber` es el `cardNumber` del producto propio. `destinationAccountNumber` es el número de 16 dígitos devuelto por la consulta del destino y debe ser distinto del origen. El CIP tiene 20 dígitos. `amount` debe ser positivo, con hasta 15 enteros y 4 decimales. `description` es el concepto opcional, de hasta 140 caracteres. Se conserva tal como se envía y se devuelve en `content[].description` del historial, en `description` del detalle y en `data.description` del evento STOMP del movimiento. Envía únicamente los campos de `TransferInput`.

| HTTP | Contrato | Acción en la app |
|---|---|---|
| `201` | `TransferView`, `status=COMPLETED` | Confirma la operación y refresca saldo e historial. |
| `200` | `TransferView`, `status=COMPLETED` | La misma solicitud ya estaba completada. Usa sus identificadores. |
| `202` | `TransferView`, `status=PENDING` | Conserva el `transferId`. Consulta el estado o reintenta esa solicitud. |
| `409` | `TransferView` con `status=REJECTED` y `rejectionCode`, o `ProblemDetail` cuando se reutiliza la clave con otros datos | Distingue las dos formas. Un rechazo terminal conserva la solicitud. Un conflicto de clave requiere recuperar la intención original. |
| `400` | Error de validación de la clave o de la petición | Corrige campos antes de confirmar una intención nueva. |

`TransferView` tiene `transferId`, `status`, los campos de entrada, `operationId`, `rejectionCode`, `createdAt`, `updatedAt` y `completedAt`. Trata `description`, `operationId`, `rejectionCode` y `completedAt` como anulables. `transferId` identifica la solicitud de Transaction. `operationId` identifica el movimiento financiero para consultar el detalle en Account.

### Consulta, reintento y destinatarios recientes

| Método y ruta | Resultado |
|---|---|
| `GET /api/transaction/transfers/{transferId}` | `200 TransferView` para cualquiera de los tres estados. Requiere `users.read`. |
| `POST /api/transaction/transfers/{transferId}/retry` | Envía cuerpo vacío. Requiere `users.update`. Devuelve `200 COMPLETED`, `202 PENDING` o `409 REJECTED` según el resultado. |
| `GET /api/transaction/transfers/recipients/recent?limit=10` | `200 RecentRecipient[]`, con límite entre 1 y 20 y defecto 10. Requiere `users.read`. Cada elemento contiene `destinationCip`, `destinationAccountNumber`, `ownerFullName` anulable, `lastTransferAt` y `available`. |

La consulta y el reintento devuelven `404` para una solicitud ajena o inexistente. Un destino reciente solo sirve para rellenar el destino y verificar su disponibilidad. Muestra `available=false` y solicita otro destino si hace falta. El importe y la confirmación pertenecen a una nueva intención. La única ruta pública de ejecución es `POST /api/transaction/transfers`.

## 9. Enums de red

Los valores se serializan exactamente como aparecen en esta tabla. Las etiquetas traducidas pertenecen a la UI.

| Campo | Valores |
|---|---|
| `document_type` | `dni`, `passport` |
| `UserResponse.status`, query `new_status` de User | `active`, `inactive`, `suspended`, `blocked` |
| `accountProvisioningStatus` | `READY`, `PENDING` |
| `token_type` | `bearer` |
| `DeviceChangeRequired.status` y respuestas de cambio de dispositivo | `device_change_required`, `awaiting_verification`, `completed`, según el paso |
| `AccountStatus` | `ACTIVE`, `INACTIVE`, `SUSPENDED`, `CLOSED`. El titular solo envía `ACTIVE` o `INACTIVE` al cambiar el estado de su cuenta. |
| `ProductResponse.type` y `CreateProductRequest.type` | `SAVINGS`, `CHECKING` |
| `ProductResponse.status` y `UpdateProductStatusRequest.status` | `ACTIVE`, `INACTIVE`, `CLOSED`. `CLOSED` es definitivo. |
| `currency` | `PEN` |
| `direction` de movimiento | `DEBIT`, `CREDIT` |
| `operationType` de movimiento | String de respuesta. Valores actuales `TRANSFER` y `SANDBOX_CREDIT`. |
| `TransferView.status` | `PENDING`, `COMPLETED`, `REJECTED` |
| `TransferView.rejectionCode` | `INVALID_AMOUNT`, `INVALID_ACCOUNT`, `ACCOUNT_NOT_FOUND`, `ACCOUNT_BLOCKED`, `INSUFFICIENT_FUNDS`, `LIMIT_EXCEEDED`, `UNAUTHORIZED`, `DUPLICATE_TRANSFER`, `INVALID_STATUS_TRANSITION`, `TIMEOUT`, `INTERNAL_ERROR`; puede ser nulo |

## 10. Errores y uso con IA

- Decide por HTTP y, cuando exista, por el código de negocio. User puede devolver `{"detail":"…"}`, una lista de validación en `detail` o `{"code":403,"isError":true,"message":"…"}`. Account usa errores con `status`, `error`, `message` y opcionalmente `code`. Transaction puede devolver `ProblemDetail` o un `TransferView` rechazado. Gateway también puede responder sin cuerpo.
- Trata `204` como éxito sin JSON. En Account, una búsqueda sin producto o cuenta puede devolver `400` y una operación sobre un producto ajeno puede devolver `409`. En una lectura sin resultados, usa el resultado vacío que defina ese endpoint.
- Distingue expiración o falta de autenticación (`401`) de permiso insuficiente (`403`). En biometría, un `403` explícito de prueba de vida pertenece a ese flujo. En transferencias, un timeout o pérdida de red deja el resultado sin confirmar. Consulta por `transferId` o recupera el resultado mediante el cuerpo y la clave originales.
- Prueba los caminos de éxito, datos inválidos, resultado vacío, código vencido o consumido, desafío de dispositivo, `PENDING` de aprovisionamiento, transferencia rechazada y repetición idempotente.

Prompt de partida para compartir con una IA de desarrollo Android:

> Implementa únicamente el flujo que te indico a partir de esta guía y del OpenAPI del Gateway. Respeta rutas, formatos, nombres de campos, enums y estados HTTP. Usa DTO separados para registro, sesión, desafío de dispositivo y transferencia. Modela explícitamente respuestas sin cuerpo, problemas HTTP y campos anulables. Usa la sesión devuelta por la activación. Maneja dinero con BigDecimal y conserva los identificadores como cadenas. Para una transferencia conserva la Idempotency-Key de cada intención. Marca cualquier discrepancia con el servidor y pide el contrato concreto antes de inventar una ruta o un campo. Usa valores ficticios en pruebas y ejemplos.

[Arranque local con Docker](docker-local.md) · [Especificación de activación](specs/registration-session.md) · [Especificación de transferencias](specs/transaction-v1.md)
