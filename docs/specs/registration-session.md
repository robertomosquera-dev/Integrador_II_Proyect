# Sesión al completar el registro

- `POST /api/user/auth/register/user` conserva el multipart, la validación biométrica, el dispositivo, `201`, el estado `inactive` y `accountProvisioningStatus`. Añade `registration_token` y `registration_expires_at`. El token temporal dura 30 minutos, se entrega solo al cliente que se registró y no es un JWT bancario. El servidor almacena un hash ligado al dispositivo.
- `PATCH /api/user/auth/users/{userId}/verify` con JSON `{code, registration_token, mac_id}` valida los tres valores para esa cuenta y consume el contexto junto con el código en la transición a `active`. Devuelve `200` y el mismo `UserLoginResponse` de login, incluida la sesión revocable en Redis y el resultado real de aprovisionamiento. El cliente usa directamente ese `access_token`.
- La verificación con JSON rechaza contextos incorrectos o caducados, códigos incorrectos, usados, vencidos o sustituidos y cualquier repetición de la activación. La regeneración conserva el vencimiento del contexto de registro. El código de correo conserva su vigencia actual de cinco minutos.
- La variante anterior con `?code=...` conserva `204` para clientes existentes y altas en curso sin contexto. Solo activa la cuenta y consume el contexto si existe. Jamás emite una sesión, incluso si se repite con un código válido. Si se pierde el contexto o la respuesta con la sesión ya emitida, se usa el login existente después de completar la activación.
- El bloqueo del usuario serializa la verificación y la regeneración. La activación, el consumo y el evento de bienvenida se confirman juntos. Account sigue aprovisionando de forma idempotente después del commit local y devuelve `READY` o `PENDING`. Las respuestas con credenciales llevan `Cache-Control: no-store`.

## Verificación

Las pruebas enfocadas de User Service aprobaron 92 casos y omitieron dos comparaciones por falta de las muestras biométricas requeridas. Se aplicó la migración `b3c4d2e850a1` sobre una base de prueba en la revisión anterior. La ejecución ampliada reprodujo el fallo preexistente de `test_admin_list_and_revoke` también en el código anterior a este cambio.

El recorrido `./scripts/account-e2e.sh compose` aprobó. Registró y activó dos usuarios mediante Gateway y usó los accesos devueltos por la activación para consultar Account y transferir. Comprobó que el contexto temporal no autentica solicitudes, que la repetición devuelve `409`, que se crean solo dos cuentas y dos eventos de bienvenida, y que el resultado persiste al reiniciar. Resend se sustituyó por el simulador durante esta prueba.

El Compose local aplicó la migración y el OpenAPI de User servido por Gateway publica los dos campos de registro y el contrato de activación. Los cambios se concentran en User Service y en las pruebas y documentación asociadas. Se conservaron el diseño del panel y el bloqueo del POST público de transferencias directas a Account.
