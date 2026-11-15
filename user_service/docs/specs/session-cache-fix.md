# Corrección del contenido de sesiones JWT en Redis

## Alcance

Aplica únicamente a los inicios de sesión de usuario por credenciales y por rostro. No cambia la autenticación de administradores, los JWT, los permisos ni la validación biométrica.

## Sesión almacenada

Después de emitir un JWT de usuario, la clave Redis `session-{jti}` guarda `user_id` (UUID), `full_name` (nombres y apellidos), `jti` y `expires_at` (fecha UTC en ISO 8601). Se conserva `is_revoked: false`, que ya forma parte del formato de sesión usado para revocación. No se guarda el JWT completo.

`user_id` y `full_name` proceden de `UserEntity` a través de los claims `sub` y `names` del JWT recién emitido y verificado; no se consulta de nuevo la base de datos. `jti` y `expires_at` proceden de ese mismo JWT. La entrada conserva la clave `session-{jti}` y su TTL se calcula con el `exp` del JWT.

Un login rechazado no crea una sesión. El login de administrador sigue sin guardar sesiones de usuario en Redis.
