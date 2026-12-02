# Especificación: identidad y autorización de Account

## Alcance

Ordenar la lectura del principal ya autenticado en Account sin cambiar el JWT emitido por User Service ni añadir una cadena de seguridad. Contrato observado en `user_service/auth/service.py`: `sub` UUID, `principal_type` (`user`/`admin`) y `permissions` como lista de nombres; Account valida firma RS256, issuer, audience, fechas y formato en `SecurityConfig`.

## Criterios y rutas afectadas

- `JwtCurrentUserAdapter` será la única lectura de subject/tipo/permisos desde el JWT de `SecurityContext`; `CurrentUserPort` seguirá siendo la abstracción usada por servicios. `SecurityConfig` aplicará autorización usando ese principal.
- Rutas personales bajo `/accounts/**`, `/products/**` y `/transfers` requieren principal `user` y permisos existentes `users.read`, `users.update` o `users.status.update`, según operación. Los servicios conservan comprobaciones de propiedad.
- Rutas administrativas actuales `/admin/**`: GET requiere `admin` + `admins.read`; escrituras requieren `admin` + `users.status.manage`. El UUID del administrador queda separado del `{userId}` objetivo.
- Headers `X-User-*` y `X-Admin-Token` no autentican ni sustituyen claims. Se conserva la credencial independiente de `/internal/**`; `X-Account-Owner-Email` sigue siendo dato del propietario para el evento de cambio administrativo, no identidad del solicitante.
- OpenAPI documentará Bearer en rutas externas y evitará atribuir Bearer a `/internal/**`, que está oculto.

## Pruebas y aceptación

Usar JWT RS256 firmados por `TestAuth` con la cadena real de seguridad. Verificar principal propio pese a headers falsificados, 401 sin token, 403 por tipo/permisos, acceso administrativo permitido solo con tipo y permiso correctos, y mantener pruebas de firma/issuer/audience/expiración/claims inválidos. Ejecutar pruebas afectadas y `cd account && ./mvnw clean verify`. No cambiar User Service/Gateway, reglas de negocio, persistencia ni contratos financieros.
