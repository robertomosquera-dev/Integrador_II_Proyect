# Administración de sesiones de usuarios

Ambos endpoints requieren JWT de administrador con permiso `users.status.manage`.

- `GET /auth/sessions/users`: devuelve sesiones de usuario activas de Redis con `user_id`, `full_name`, `jti` y `expires_at`; devuelve `[]` si no hay sesiones. Utiliza SCAN y no consulta PostgreSQL.
- `DELETE /auth/sessions/users/{jti}`: marca la sesión existente como revocada conservando su expiración; devuelve 204 o 404 si no existe o ya fue revocada.
- Las sesiones revocadas se excluyen de la lista y el middleware rechaza su JWT. Los tokens de administrador no se consultan en Redis. Una solicitud sin autenticación recibe 401 y una sin permiso recibe 403.
