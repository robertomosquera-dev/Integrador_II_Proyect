# Integración Android del cambio de dispositivo

Este flujo permite vincular una cuenta activa a un dispositivo nuevo. El usuario comienza con su documento y contraseña, confirma un código que llega al correo de la cuenta y vuelve a iniciar sesión desde el dispositivo nuevo para recibir un JWT.

Esta es una operación distinta de la [activación del registro](specs/registration-session.md). La activación devuelve el JWT al confirmar el correo. La confirmación del cambio de dispositivo devuelve `login_required: true` y la app completa un login por credenciales.

## Secuencia

```mermaid
sequenceDiagram
    participant A as Android (dispositivo nuevo)
    participant G as Gateway / User Service
    participant C as Correo de la cuenta
    A->>G: POST /api/user/auth/login/credentials/user
    G-->>A: 202 device_change_required
    A->>G: POST /api/user/auth/device-change/request
    G-->>A: 200 awaiting_verification
    G-->>C: Código de seis dígitos vía Notification
    A->>G: POST /api/user/auth/device-change/confirm
    G-->>A: 200 completed, login_required true
    A->>G: POST /api/user/auth/login/credentials/user
    G-->>A: 200 UserLoginResponse con JWT
```

Android llama a Gateway. En la PC de desarrollo es `http://localhost:8080` y en el emulador Android de esa PC es `http://10.0.2.2:8080`. Los tres endpoints del flujo reciben `Content-Type: application/json` y se llaman sin Bearer. El cliente guarda provisionalmente el desafío y envía `temporary_credential` como campo JSON. [Guía general Android](android-api.md)

## 1. Detectar el dispositivo nuevo

**`POST /api/user/auth/login/credentials/user`**

```json
{
  "document": "00123456",
  "password": "<contraseña ingresada>",
  "mac_id": "instalacion-a10f4a"
}
```

| Campo | Contrato |
|---|---|
| `document` | Cadena de 1 a 10 caracteres. Conserva ceros iniciales. |
| `password` | Cadena de 1 a 50 caracteres para este endpoint. |
| `mac_id` | Cadena de 1 a 50 caracteres. Identifica al dispositivo que solicita acceso. Usa el identificador estable de la instalación y reutiliza exactamente ese valor al finalizar. |

User Service valida el documento, la contraseña y que la cuenta esté `active`. Si `mac_id` coincide con el que ya está vinculado, responde `200 UserLoginResponse` y la app entra directamente. Si difiere, fija el nuevo identificador en un desafío y responde **`202`**, con este cuerpo:

```json
{
  "status": "device_change_required",
  "temporary_credential": "<credencial temporal devuelta por el servicio>",
  "expires_at": "2026-12-05T18:10:00Z"
}
```

La credencial es opaca, tiene **43 caracteres** y dura **10 minutos desde su creación**. `expires_at` viene con zona horaria. El DTO `DeviceChangeRequired` carece de `access_token` y de `accountProvisioningStatus`. Android debe distinguir el `202` del `200` antes de deserializar. Hasta confirmar, el dispositivo vinculado y la biometría existente permanecen vigentes.

**Entrada desde login facial.** `POST /api/user/auth/login/face` busca al usuario por su `mac_id` asociado y exige sus capturas biométricas. El desafío de cambio solo se obtiene con el login por documento y contraseña. Si el usuario está en un dispositivo nuevo, la pantalla facial puede dirigirlo al formulario de credenciales.

## 2. Solicitar el correo

**`POST /api/user/auth/device-change/request`**

```json
{
  "temporary_credential": "<credencial del 202>"
}
```

Envía únicamente la credencial. La cuenta, el correo y el `mac_id` nuevo ya quedaron asociados al desafío. Campos adicionales como `email`, `user_id`, `new_device` o `mac_id` se rechazan con `422`.

**`200 OK`**

```json
{
  "status": "awaiting_verification"
}
```

El servidor genera un código de **seis dígitos** y registra su envío al correo de la cuenta. Notification lo entrega de forma asíncrona. El `200` permite mostrar el formulario del código y significa que el envío quedó preparado. La llegada al buzón depende de Notification y del proveedor de correo. El código dura **hasta cinco minutos desde que se generó**, sin superar la expiración del desafío original. La respuesta no incluye una fecha de expiración separada para el código. La autoridad para validar plazos es el servidor.

**Reenvío.** Volver a llamar a `/request` con un desafío que ya pasó a `awaiting_verification` responde `409`. El contrato admite una sola emisión por desafío. Si hace falta un código nuevo, inicia el flujo desde el login por credenciales y usa la nueva credencial temporal. Si el primer envío quedó sin respuesta por un timeout y el código llega al correo, se puede confirmar con la credencial que ya se tenía.

**Variante de pruebas internas.** Una configuración explícita del servidor en desarrollo puede añadir `development_code`. El flujo Android pide el código de correo al usuario y funciona con el cuerpo normal.

## 3. Confirmar el cambio

**`POST /api/user/auth/device-change/confirm`**

```json
{
  "temporary_credential": "<misma credencial del 202>",
  "code": "012345"
}
```

`code` es una cadena de **exactamente seis dígitos ASCII**. Mantén el cero inicial. El dispositivo queda fijado por el login inicial, así que tampoco se envía `mac_id` en este paso.

**`200 OK`**

```json
{
  "status": "completed",
  "login_required": true
}
```

User Service vuelve a verificar que el desafío corresponde a la cuenta activa y que el dispositivo anterior sigue siendo el asociado. Si el código es correcto, cambia el identificador vinculado, consume la credencial y el código, y revoca las sesiones anteriores de usuario que tiene registradas en Redis. La biometría registrada permanece almacenada. Un segundo `/confirm` con la misma credencial devuelve `401`.

La revocación se comprueba en las rutas de User Service. Gateway, Account y Transaction validan el JWT de forma local y pueden seguir aceptando un JWT anterior hasta que expire. La app desecha localmente cualquier token previo cuando completa el cambio.

## 4. Abrir sesión desde el dispositivo recién vinculado

Con `login_required: true`, llama otra vez a **`POST /api/user/auth/login/credentials/user`** con el mismo documento, la contraseña y el **mismo `mac_id` nuevo**. Si la contraseña sigue en memoria durante el flujo puede reutilizarse para este paso. Si ya no está disponible, solicita que se introduzca de nuevo. Persiste las credenciales de sesión según la política de la app y limpia la contraseña y el contexto del cambio al concluir.

**`200 UserLoginResponse`**

```json
{
  "access_token": "<nuevo JWT>",
  "token_type": "bearer",
  "accountProvisioningStatus": "READY"
}
```

Usa el nuevo JWT en llamadas protegidas. `accountProvisioningStatus` acepta `READY` o `PENDING`. Si está `PENDING`, muestra el estado de aprovisionamiento. Si este login vuelve a responder `202`, el servidor sigue viendo un dispositivo distinto. Muestra el nuevo desafío y comprueba que se conservó el identificador esperado.

## Errores y recuperación

| Paso | HTTP | Interpretación y acción Android |
|---|---|---|
| Login | `401` | Documento o contraseña inválidos, o cuenta no disponible. Mantén el formulario de login. |
| Login | `429` | Bloqueo temporal por intentos de login. Pausa los reintentos. El valor de 5 intentos de la tabla de abajo pertenece al código de cambio y es independiente del login. |
| Solicitar código | `409` | El desafío ya avanzó o dejó de corresponder a la cuenta. Si pudo encolarse el correo en un envío anterior, permite ingresar el código recibido. Si hay que emitir otro código, inicia un desafío nuevo. |
| Confirmar | `400` | Código bien formado pero incorrecto. Los primeros cuatro errores de código permiten corregirlo dentro de la vigencia. |
| Confirmar | `409` | Falta solicitar el código, cambió la cuenta o el dispositivo anterior, u otro usuario ya tiene asignado el nuevo identificador. Guía al paso que corresponda. |
| Confirmar | `429` | Se agotaron los cinco intentos de código. El desafío se bloquea y un nuevo intento requiere iniciar el flujo desde el login. |
| Solicitar o confirmar | `410` | Desafío o código vencido. Descarta el contexto y vuelve al login. |
| Solicitar o confirmar | `401` | Credencial desconocida, consumida o invalidada. Vuelve al login. Si hubo un timeout en la confirmación, un `200` en el login del nuevo dispositivo recupera la sesión si el cambio se aplicó. |
| Cualquiera | `422` | JSON inválido, campo extra, longitud incorrecta o código con formato erróneo. Corrige el DTO. |
| Cualquiera | Error de red o `5xx` | Trata el resultado como incierto. Evita repetir automáticamente la confirmación, porque puede consumir un intento. Tras una confirmación incierta, comprueba primero con el login del nuevo dispositivo. |

Los errores de negocio de `/request` y `/confirm` tienen `{"code": 400, "isError": true, "message": "Código incorrecto"}` o el código HTTP correspondiente. Valida formato y decide por ruta, estado HTTP y fase de la UI. Los errores de validación de FastAPI pueden tener una lista en `detail`. El login usa un `detail` de texto en el `401`.

## Checklist de implementación Android

- Modelar `UserLoginResponse` para el `200` y `DeviceChangeRequired` para el `202`. Los estados públicos son `device_change_required`, `awaiting_verification` y `completed`. Son solo valores de respuesta.
- Usar DTO específicos para solicitar y confirmar. Mantener documento, identificador del dispositivo, credencial y código como cadenas. El PIN de cambio contiene seis dígitos. El de activación de una cuenta nueva contiene cinco.
- Deshabilitar solicitudes duplicadas mientras la operación está en curso. Conservar el `mac_id` a través de las pantallas y durante el login final.
- Mantener el desafío y la contraseña en memoria durante el flujo. Si se pierde ese estado, volver al login. Evitar capturar contraseña, credencial, código o JWT en logs, analítica, URLs y prompts.
- Pruebas mínimas de cliente. Login en dispositivo conocido (`200`), dispositivo nuevo (`202`), solicitud de correo (`200`), código con cero inicial, código incorrecto (`400`), caducado (`410`), quinto error (`429`), confirmación correcta y login final con el mismo `mac_id`. Añadir recuperación después de timeout y el caso de aprovisionamiento `PENDING`.

## Referencias del repositorio

- [Esquemas de login y cambio de dispositivo](../user_service/auth/schemas.py)
- [Rutas y revocación de sesiones](../user_service/auth/router.py)
- [Vigencia, estados e intentos](../user_service/auth/device_change.py)
- [Pruebas de cambio de dispositivo](../user_service/test/test_device_change.py)

El informe se contrastó con el código y las pruebas del repositorio. La documentación de Swagger se sirve en `/openapi/user` desde Gateway cuando el entorno está levantado.
