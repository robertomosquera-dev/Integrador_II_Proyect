# Activación temporal de usuarios

## Registro y acceso

- Toda cuenta de usuario nueva se guarda como `INACTIVE`. El cliente no puede elegir el estado: `UserRequest` rechaza campos adicionales, incluido `status`.
- El inicio de sesión por credenciales y el facial solo emiten un token para usuarios `ACTIVE`.
- El registro y la autenticación de administradores conservan su comportamiento actual.

## `PATCH /auth/users/{user_id}/verify`

Recibe únicamente `user_id` como UUID de ruta. Es público: no requiere JWT, cuerpo ni consulta. Es un endpoint temporal para activar cuentas durante el desarrollo.

| Estado actual | Resultado |
| --- | --- |
| `INACTIVE` | Cambia a `ACTIVE`; HTTP 204 sin cuerpo |
| `ACTIVE` | Permanece `ACTIVE`; HTTP 204 sin cuerpo |
| `BLOCKED` o `SUSPENDED` | No cambia; HTTP 409 |
| Usuario inexistente | HTTP 404 |

La activación no envía correos ni implementa OTP.
