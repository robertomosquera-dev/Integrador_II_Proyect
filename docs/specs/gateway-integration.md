# Gateway + Account + User Service

## Estado contrastado y alcance

Gateway ya usa Spring Cloud Gateway **Server MVC** (Spring Boot 4.2.0, Spring Cloud 2026.0.0 / Gateway 5.1.0, Java configurado 25; este entorno dispone de JDK 25). User Service es FastAPI y Account es Spring Boot. Se conserva MVC, las rutas y la emisión/validación JWT existentes; se añade solo el cableado necesario, documentación OpenAPI y pruebas de proceso.

La prueba conjunta existente `scripts/account-e2e.sh` / `AccountUserSystem` ya inicia Account y User Service con bases separadas, RSA temporal, outbox sin entrega y HTTP real. Se adaptará para añadir Gateway y enviar por él las peticiones de cliente. Aprovisionamiento User Service → Account permanece directo e interno. Las rutas internas no se exponen por Gateway.

## Contrato externo

- `/api/user/**` reenvía a User Service quitando únicamente `/api/user`; `/api/account/**` hace lo propio para Account. Query, body, multipart, `Authorization` y estado de respuesta se conservan.
- Solo son públicas las operaciones previas a autenticación existentes: registro usuario, logins usuario/admin/facial, verificación y regeneración de activación con UUID, y solicitud/confirmación de cambio de dispositivo. El resto requiere JWT RS256 válido (issuer, audience, expiración, UUID `sub`, `principal_type` y permisos tipados); los servicios conservan sus propios permisos y propiedad.
- Se bloquean rutas internas directas y prefijadas. Se quitan headers externos de identidad y `X-Internal-Token`; el Gateway no crea identidad para los servicios.
- Una única Swagger UI selecciona los OpenAPI servidos por `/openapi/user` y `/openapi/account`; las especificaciones se obtienen de cada servicio, conservan multipart/Bearer y apuntan a `/api/user` o `/api/account`.
- Timeouts y límites finitos de carga se ajustan al contrato de User Service: video MP4 hasta 10 MiB, más la foto y el multipart.

## Pruebas y aceptación

Pruebas Gateway verifican destino/path/query/header/status, multipart, JWT válido/inválido, bloqueo interno y ambas especificaciones con `servers` públicos. Los recorridos de proceso reutilizan el runner único y sus dos recursos biométricos externos, sin simular HTTP, persistencia, firma/verificación ni outbox.

Criterios: archivos biométricos y su historial no están en las referencias Git saneadas; copias de prueba están fuera del repositorio e ignoradas/no indexadas; rutas, seguridad y Swagger funcionan; runner completa registro/activación/login, recuperación `PENDING → READY`, transferencias y consultas mediante Gateway. Si el material disponible no cubre identidades distintas que exige una prueba negativa, se reportará como pendiente, sin duplicar identidades ni simular biometría.

Verificación: `JAVA_HOME=$HOME/.sdkman/candidates/java/25.0.4-amzn ./account/mvnw -f gateway/pom.xml test`; `./scripts/account-e2e.sh`; `./account/mvnw clean verify`; regresiones User Service que usan fixtures y sus demás regresiones directas. El runner recibe `ACCOUNT_E2E_FACE` y `ACCOUNT_E2E_LIVE_VIDEO` como rutas externas; jamás escribe los archivos en logs o artefactos.
