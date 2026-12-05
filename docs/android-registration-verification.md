# Android · Verificar el registro por código de correo

La verificación del alta abre la sesión automáticamente. Android envía el código recibido por correo, el contexto devuelto por el registro y el mismo identificador de dispositivo. La respuesta exitosa entrega el JWT que la app usa desde ese momento.

Todos los endpoints se llaman a través de Gateway. Usa la Base URL configurada para tu entorno y conserva el prefijo `/api/user`. [Guía general de API para Android](android-api.md)

## 1. Del registro a la pantalla del código

`POST /api/user/auth/register/user` conserva el multipart con las partes `request`, `face` y `face_video`. En el JSON de la parte `request`, el identificador de la instalación se llama `mac_address`.

Ante `201 Created`, presenta la pantalla de verificación. Guarda estos valores en el estado del flujo de registro:

| Dato | De dónde sale | Uso |
|---|---|---|
| `id` | Respuesta de registro | UUID para el path de la verificación y el reenvío |
| `registration_token` | Respuesta de registro | Credencial temporal opaca de 43 caracteres ligada a la cuenta y el dispositivo |
| `registration_expires_at` | Respuesta de registro | Fecha con zona horaria. El contexto dura 30 minutos desde su emisión. |
| Identificador de la instalación | El `mac_address` enviado al registrar | Se manda como `mac_id` en el JSON de verificación. Conserva el mismo valor. |

El usuario llega con `status: "inactive"`. El `201` contiene el contexto de registro y datos del usuario. El acceso bancario empieza al recibir el `access_token` de activación. `accountProvisioningStatus: "READY"` en el registro solo indica que la cuenta bancaria se preparó. Por sí mismo, ese estado no habilita una sesión.

El primer código se genera durante el registro. Notification envía el correo de forma asíncrona. Cada código tiene **cinco dígitos** y vence **cinco minutos** después de su generación. `registration_expires_at` corresponde al contexto de 30 minutos, por lo que un temporizador basado en ese campo muestra el vencimiento del contexto.

## 2. Confirmar el correo y abrir sesión

`PATCH /api/user/auth/users/{userId}/verify` con `Content-Type: application/json`. La ruta es pública y la autorización de este paso viene en el cuerpo. Excluye el encabezado Bearer del interceptor para esta llamada.

```json
{
  "code": "12345",
  "registration_token": "<valor exacto del 201>",
  "mac_id": "instalacion-7d35c9d3"
}
```

Usa el `id` del registro para reemplazar `{userId}`. Envía `code` como cadena de exactamente cinco dígitos. El token acepta 43 caracteres del alfabeto URL seguro y `mac_id` tiene de 1 a 50 caracteres. El body solo admite esos tres campos. La contraseña, la foto y el video se enviaron en el registro inicial.

**Respuesta `200 OK`, esquema `UserLoginResponse`**

```json
{
  "access_token": "<JWT emitido por User Service>",
  "token_type": "bearer",
  "accountProvisioningStatus": "READY"
}
```

1. Guarda `access_token` con el mismo mecanismo de sesión que utiliza el login de credenciales.
2. Elimina el contexto temporal y el código de la pantalla. Navega a la zona autenticada directamente. El flujo normal termina sin llamar al login.
3. Usa `Authorization: Bearer <access_token>` para `GET /api/user/users/me` y las demás peticiones protegidas.
4. Si `accountProvisioningStatus` es `READY`, carga `GET /api/account/accounts/me/summary` y `GET /api/account/products` para mostrar los datos bancarios. Si es `PENDING`, la sesión sigue siendo válida. Muestra el perfil y el estado de preparación de la cuenta. El aprovisionamiento se vuelve a intentar con un login válido en el flujo de recuperación existente.

La activación consume el código y la credencial temporal. Una segunda verificación con el mismo JSON devuelve `409`. Al confirmar, User Service emite el evento de bienvenida una sola vez por activación.

### Ejemplo de modelos Kotlin

Con kotlinx.serialization, los nombres del JSON se pueden mantener con `@SerialName`. Adapta los modelos al serializador del proyecto y reutiliza el DTO de sesión que ya usa el login.

```kotlin
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class VerifyRegistrationRequest(
    val code: String,
    @SerialName("registration_token") val registrationToken: String,
    @SerialName("mac_id") val macId: String,
)

@Serializable
enum class AccountProvisioningStatus { READY, PENDING }

@Serializable
data class UserLoginResponse(
    @SerialName("access_token") val accessToken: String,
    @SerialName("token_type") val tokenType: String,
    val accountProvisioningStatus: AccountProvisioningStatus,
)
```

## 3. Reenviar un código

`POST /api/user/auth/users/{userId}/activation-code`, sin body ni Bearer. Usa el mismo `id`.

- **`204 No Content`** significa que User Service preparó un código nuevo. Lee el estado HTTP directamente, ya que la respuesta está vacía.
- El código nuevo sustituye al anterior y tiene su propia vigencia de cinco minutos. Conserva el mismo `registration_token`, `mac_id` y `registration_expires_at`. El reenvío no amplía la vigencia del contexto.
- **`409 Conflict`** indica que el usuario no existe o ya no está pendiente de activación. Si el usuario ya confirmó su correo, dirige al login.
- Mientras el reenvío esté pendiente, deshabilita el botón. Ante un timeout evita reenviar automáticamente, porque un segundo envío podría reemplazar el código que ya va camino al buzón.

## 4. Manejar errores y recuperar el flujo

| Resultado de `PATCH /verify` | Acción en Android |
|---|---|
| `200` | Usa el JWT y cierra el flujo de alta. |
| `422` | Corrige el JSON o el formato del PIN. FastAPI puede devolver una lista de errores en `detail`. |
| `409` con código rechazado, vencido o reemplazado | Permite corregirlo o reenviarlo si el contexto sigue vigente. |
| `409` por contexto inválido, consumido o vencido | Comprueba que se usaron el token y el dispositivo originales. Si el alta ya se confirmó, ofrece el login. Si se perdió el contexto con la cuenta aún pendiente, aplica la recuperación descrita abajo. |
| Timeout, conexión interrumpida o `5xx` | El resultado puede haberse aplicado. Evita reiniciar el registro; si la verificación terminó y solo se perdió el JWT, un login válido recupera la sesión. |

### Compatibilidad y recuperación

La ruta anterior `PATCH /api/user/auth/users/{userId}/verify?code=...` sigue disponible para un alta sin contexto, por ejemplo si caducó `registration_token` o si el usuario cerró la app y perdió el estado. Si el código también venció, solicita uno nuevo primero. Esta variante activa la cuenta y devuelve **`204` sin JWT**. Después, el login por credenciales abre la sesión. Reserva esta variante para recuperación o clientes anteriores; el alta Android normal debe usar el JSON de la sección 2.

Guarda el contexto solo durante el alta. Mantén contraseñas, códigos, contextos y JWT fuera de logs, analítica y prompts de IA. Evita registrar las URLs del flujo legado, que incluye el código como parámetro. La respuesta de registro y la respuesta que abre sesión llevan `Cache-Control: no-store`.

## Casos que debe probar Android

- El `201` abre la pantalla de código y conserva el identificador del dispositivo.
- El código correcto abre sesión directamente y permite consultar `/users/me`.
- El código incorrecto o vencido queda en la pantalla. Reenviar invalida el código anterior y permite verificar el nuevo con el mismo contexto.
- La confirmación duplicada o con otro dispositivo recibe `409`.
- El flujo representa `READY` y `PENDING` de forma separada.
- Si se perdió la respuesta del primer intento de verificación, el login recupera la sesión después del alta.

La activación usa **cinco dígitos** y devuelve el JWT al confirmar. El [cambio de dispositivo](android-device-change.md) usa **seis dígitos**, devuelve `login_required: true` y requiere login posterior.

[Especificación y pruebas del acceso automático](specs/registration-session.md) · [Esquemas de User Service](../user_service/auth/schemas.py)
