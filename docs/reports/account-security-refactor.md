# Account: refactor de identidad y autorización

**Estado: COMPLETO.** User Service y Gateway no fueron modificados.

## Resultado

Account ya validaba JWT RS256 con issuer, audience, expiración y formato de claims, protegía `/internal/**` con `X-Internal-Token` y exigía tipo/permisos en las rutas externas. Se conservó ese comportamiento. Ahora `JwtCurrentUserAdapter` lee `sub`, `principal_type`, `permissions`, `email` y `names` en un principal inmutable a través de `CurrentUserPort`; la autorización de `SecurityConfig` consulta esa misma abstracción. Se retiró el `UserClient` comentado que aún mostraba `X-User-Id` y su DTO sin uso. Los headers de identidad falsificados no autentican ni reemplazan los claims.

La identidad de las operaciones personales procede del JWT y sus servicios mantienen las comprobaciones de propiedad de cuentas/productos. Las rutas administrativas conservan el `{userId}` objetivo separado del `sub` del administrador.

## Rutas y permisos

- Operaciones propias `/accounts/**`, `/products/**`, `/transfers`: JWT de tipo `user`; lectura requiere `users.read`, escrituras `users.update`, cambios personales de estado `users.status.update`.
- Consultas `GET /admin/**`: tipo `admin` y `admins.read`.
- Escrituras `/admin/**`: tipo `admin` y `users.status.manage`.
- `/internal/**`: solo credencial independiente `X-Internal-Token`; Bearer por sí solo no concede acceso. OpenAPI conserva Bearer para la API externa y oculta el controller interno.
- `X-Account-Owner-Email` permanece como metadato del propietario para el evento del cambio administrativo; no se usa para identificar ni autorizar al solicitante.

## Evidencia

Pruebas de seguridad con la cadena Spring Security y JWT de prueba firmados: identidad A prevalece ante headers `X-User-*`, headers sin JWT reciben 401, token inválido/claims mal formados se rechazan, usuario sin acceso administrativo recibe 403, admin con `admins.read` consulta el userId objetivo, permiso sin tipo correcto o ausente recibe 403, y rutas internas conservan su credencial propia. Las pruebas existentes de propiedad del recurso permanecen activas.

- `cd account && ./mvnw clean verify`: **184 Surefire + 90 Failsafe = 274 aprobadas**, 0 fallidas, 0 omitidas; incluye PostgreSQL real de Testcontainers.

Sin cambios de contrato JWT, HTTP, esquema ni dependencias. No se hicieron cambios en User Service/Gateway. No quedan limitaciones conocidas para este alcance.
