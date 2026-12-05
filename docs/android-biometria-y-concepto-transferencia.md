# Android · Cambios en biometría y concepto de transferencia

Esta guía cubre el registro, el login facial y la visualización del concepto en movimientos. Todas las rutas HTTP pasan por Gateway. Los nombres de los campos distinguen mayúsculas y minúsculas.

| Flujo | Cambio del backend | Ajuste en Android |
|---|---|---|
| Registro y login facial | El servidor comprueba la prueba de vida del video y después la identidad. En registro, la foto y los rostros del video deben coincidir. En login, ambos deben coincidir con el titular de la cuenta. | Capturar foto y video de la misma persona en el mismo intento. Manejar por separado captura insuficiente, rechazo biométrico e indisponibilidad. |
| Transferencias y movimientos | Account ahora conserva el concepto escrito por el emisor en el débito y en el crédito, incluso entre productos del mismo titular. | Enviar `description` y mostrarlo desde el historial, el detalle o el evento STOMP. Tratar el campo nulo como ausencia de concepto. |

## 1. Registro y login facial

### Qué enviar

Ambas operaciones usan `multipart/form-data` y son públicas en Gateway.

| Operación | Partes del formulario | Respuesta exitosa |
|---|---|---|
| `POST /api/user/auth/register/user` | `request` como campo de texto con el JSON de registro, `face` como imagen binaria y `face_video` como video binario. El JSON contiene `mac_address`. | `201 RegistrationResponse` con `id`, `status=inactive`, `registration_token`, `registration_expires_at` y `accountProvisioningStatus`, entre otros datos del usuario. |
| `POST /api/user/auth/login/face` | `mac_id` como campo de texto, `face` como imagen binaria y `face_video` como video binario. | `200 UserLoginResponse` con `access_token`, `token_type="bearer"` y `accountProvisioningStatus`. |

Usa el mismo identificador de instalación. Se llama `mac_address` en el JSON de registro y `mac_id` en el login facial y en la activación. Envía una foto decodificable con un solo rostro y un video MP4 codificado con H.264 o MPEG-4. El video debe durar de 1 a 10 segundos, tener 5–60 FPS, entre 8 y 600 cuadros y 64–1920 píxeles por eje. El máximo es 10 MiB por archivo. Mantén un solo rostro visible durante la grabación y verifica la orientación del video antes de subirlo. [Contrato completo de registro y login](android-api.md)

El servidor toma ocho muestras del video. Si una captura se rechaza, solicita un nuevo par de foto y video. Android envía los archivos y el identificador de instalación. La decisión se toma en el servidor.

### Activación y sesión

Después del `201` de registro, conserva el contexto y abre la pantalla del código. Envía `PATCH /api/user/auth/users/{userId}/verify` con este JSON.

```json
{
  "code": "12345",
  "registration_token": "<registration_token del registro>",
  "mac_id": "instalacion-7d35c9d3"
}
```

El `200` de activación con contexto ya entrega la sesión. Usa su `access_token` directamente. Tanto en ese flujo como en el login facial, `accountProvisioningStatus` puede ser `READY` o `PENDING`. Activa las funciones bancarias cuando el aprovisionamiento esté `READY`. [Guía de activación por código](android-registration-verification.md)

### Qué hacer según el resultado

| HTTP | Significado en el flujo biométrico | Acción en Android |
|---|---|---|
| `422` | Formulario inválido, archivo inválido o muestras de rostro insuficientes. En registro también puede indicar que la foto y el video no coinciden. | Marca el campo si hay un error de formulario. Ante un error de captura, muestra la indicación del servidor y permite tomar de nuevo la foto y el video. |
| `403` | Prueba de vida rechazada. | Informa que no se pudo verificar la prueba de vida y ofrece una nueva captura. |
| `401` | Login facial rechazado por identidad, cuenta o dispositivo. | Muestra el mensaje genérico del login. Para iniciar el flujo en un dispositivo nuevo, usa el login por credenciales. |
| `413` | Archivo superior al límite. | Informa el límite de 10 MiB por archivo y pide una captura dentro de ese límite. |
| `429` | Login temporalmente bloqueado. | Muestra el bloqueo y detén los reintentos automáticos. |
| `503` | Evaluación de prueba de vida o identidad indisponible. | Muestra un error temporal del servicio y ofrece volver a intentar más tarde. |

Distingue el cuerpo de error biométrico `{ "code": 422, "isError": true, "message": "Captura insuficiente. Repite el video con un solo rostro visible." }` del cuerpo estándar de FastAPI con `detail`. En los errores de formulario, `detail` puede contener un arreglo de validaciones. Guarda la sesión únicamente si recibes una respuesta exitosa con `access_token`.

## 2. Enviar el concepto de una transferencia

Usa `POST /api/transaction/transfers` con `Authorization: Bearer <access_token>`, permiso `users.update` y `Idempotency-Key` de hasta 64 caracteres. Añade el concepto al campo opcional `description`. Admite hasta 140 caracteres y el servidor conserva el texto y sus espacios.

```json
{
  "productAccountNumber": "0000123412345678",
  "destinationCip": "00001234567890123456",
  "destinationAccountNumber": "0000987654321098",
  "amount": 25.50,
  "currency": "PEN",
  "description": "Pago del almuerzo"
}
```

- Si el usuario deja el concepto sin informar, omite el campo o envía `null`.
- Ante una respuesta perdida, conserva la clave y el cuerpo originales, incluido el concepto. Si ya tienes `transferId`, puedes consultar `GET /api/transaction/transfers/{transferId}` o solicitar `POST /api/transaction/transfers/{transferId}/retry`. El reintento usa la solicitud guardada.
- `201` indica una transferencia nueva completada, `200` devuelve una ya completada y `202` indica estado pendiente. Cambiar el concepto al reutilizar la clave original devuelve `409`.
- `transferId` identifica la solicitud de Transaction. El `operationId` confirmado permite consultar el detalle del movimiento en Account. [Contrato de transferencia y recuperación](android-api.md#8-transferencia-y-destinatarios)

## 3. Mostrar el concepto en movimientos

| Pantalla o canal | Ruta o destino | Campo que se debe leer |
|---|---|---|
| Historial del producto | `GET /api/account/products/{productId}/history?page=0&size=20` | `content[].description` |
| Detalle del movimiento | `GET /api/account/products/{productId}/movements/{operationId}` | `description` |
| Actualización en vivo | `/ws/account`, destino STOMP `/user/queue/movements` | `data.description` en `PRODUCT_MOVEMENT_CREATED` |

El historial y el detalle requieren el JWT del titular y `users.read`. En Kotlin, modela el campo en cada DTO de lectura como `val description: String? = null`. Usa `direction` (`DEBIT` o `CREDIT`) y `operationType` para la etiqueta automática de la interfaz. Muestra el concepto original aparte y oculta esa línea cuando sea `null`. Los movimientos antiguos pueden devolverlo nulo.

Para abrir el detalle, conserva el `productId` de la pantalla y pasa el `operationId` de la fila. Una transferencia entre productos propios tiene dos asientos con el mismo `operationId`. Para deduplicar el historial y WebSocket, usa el `id` del asiento HTTP y el `data.movementId` de STOMP. [Historial y detalle](android-banking.md) · [Contrato STOMP y recuperación](contracts/realtime-movements-notifications.md)

## 4. Casos para validar en Android

- Registro con una captura válida abre la pantalla de código. La activación abre sesión con el token recibido.
- Login facial válido abre sesión. Foto y video de personas distintas, captura insuficiente y evaluación indisponible muestran sus estados de error y dejan el flujo sin una sesión nueva.
- Una transferencia con «Pago del almuerzo» muestra el concepto en los historiales y detalles del emisor y el destinatario. También aparece en el evento STOMP si la app está conectada.
- La UI oculta el concepto de movimientos sin descripción y mantiene separados el débito y el crédito de una transferencia entre productos propios.
- Repetir la solicitud con la misma clave y contenido conserva el movimiento y el concepto. Reutilizar la clave con otro concepto muestra el conflicto.

[Informe de biometría y límites de la verificación](reports/biometric-validation.md) · [Informe de transferencias con respuestas verificadas](reports/transfer-description.md)
