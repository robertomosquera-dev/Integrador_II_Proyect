# Gateway + Account + User Service

## Estado contrastado y alcance

Gateway ya usa Spring Cloud Gateway **Server MVC** (Spring Boot 4.2.0, Spring Cloud 2026.0.0 / Gateway 5.1.0, Java configurado 25; este entorno dispone de JDK 25). User Service es FastAPI y Account es Spring Boot. Se conserva MVC, las rutas y la emisión/validación JWT existentes; se añade solo el cableado necesario, documentación OpenAPI y pruebas de proceso.

La prueba conjunta existente `scripts/account-e2e.sh` / `AccountUserSystem` inicia Account, User Service y Gateway con bases separadas, RSA temporal, outbox sin entrega y HTTP real. Las peticiones de cliente pasan por Gateway; el aprovisionamiento User Service → Account permanece directo e interno. Las rutas internas no se exponen por Gateway.

## Contrato externo

- `/api/user/**` reenvía a User Service quitando únicamente `/api/user`; `/api/account/**` hace lo propio para Account. Query, body, multipart, `Authorization` y estado de respuesta se conservan.
- Solo son públicas las operaciones previas a autenticación existentes: registro usuario, logins usuario/admin/facial, verificación y regeneración de activación con UUID, y solicitud/confirmación de cambio de dispositivo. El resto requiere JWT RS256 válido (issuer, audience, expiración, UUID `sub`, `principal_type` y permisos tipados); los servicios conservan sus propios permisos y propiedad.
- Se bloquean rutas internas directas y prefijadas. Se quitan headers externos de identidad y `X-Internal-Token`; el Gateway no crea identidad para los servicios.
- Una única Swagger UI selecciona los OpenAPI servidos por `/openapi/user` y `/openapi/account`; las especificaciones se obtienen de cada servicio, conservan multipart/Bearer y apuntan a `/api/user` o `/api/account`.
- Timeouts y límites finitos de carga se ajustan al contrato de User Service: video MP4 hasta 10 MiB, más la foto y el multipart.

## Pruebas y aceptación

Pruebas Gateway verifican destino/path/query/header/status, multipart, JWT válido/inválido, bloqueo interno y ambas especificaciones con `servers` públicos. Los recorridos de proceso reutilizan el runner único y sus dos recursos biométricos externos, sin simular HTTP, persistencia, firma/verificación ni outbox.

### Hallazgo de transporte multipart (corregido)

La comparación con Uvicorn real confirmó que el `RestClient` saliente del Gateway usaba el cliente JDK con `HTTP_2` por defecto sobre `http://`, iniciando h2c (`Upgrade: h2c`, `Connection: Upgrade, HTTP2-Settings`). Uvicorn solo sirve HTTP/1.1 y respondía 400 antes de procesar el cuerpo. El multipart tenía boundary y longitud válidos. El Gateway ahora usa HTTP/1.1 hacia upstream, conserva el `Content-Type`/boundary y transmite el cuerpo con framing chunked; además elimina `HTTP2-Settings`, que no quedaba eliminado solo al retirar los headers hop-by-hop `Connection` y `Upgrade`.

Criterio de regresión: una petición h2c-capable del cliente debe llegar a Uvicorn como HTTP/1.1 sin `Upgrade` ni `HTTP2-Settings`; el runner compara registro HTTP/1.1 directo con registro real a través de Gateway usando Uvicorn, biometría y bases reales de prueba. La prueba de unit testing valida framing contra un upstream HTTP y el runner valida el comportamiento contra Uvicorn real.

Criterios: fixtures biométricos locales están ignorados, fuera del índice e historial; rutas, seguridad y Swagger funcionan; runner completa registro/activación/login, recuperación `PENDING → READY`, transferencias y consultas mediante Gateway. Las pruebas negativas biométricas conservan identidades distintas. La matriz de cuentas de tres personas requiere una tercera identidad facial además de `phone_true.jpeg` y `phone_false.jpeg`; un fotograma del video pertenece a la primera identidad y no la sustituye.

Verificación: `JAVA_HOME=$HOME/.sdkman/candidates/java/25.0.4-amzn ./account/mvnw -f gateway/pom.xml clean verify`; `./scripts/account-e2e.sh`; `./account/mvnw clean verify`; regresiones User Service que usan fixtures y sus demás regresiones directas. El runner/fixtures reciben `ACCOUNT_E2E_FACE`, `ACCOUNT_E2E_FACE_OTHER` y `ACCOUNT_E2E_LIVE_VIDEO` como rutas externas; jamás escriben los archivos en logs o artefactos.

## Refactor de seguridad JWT del Gateway

Alcance acotado a `org.app.gateway.security`: `SecurityConfiguration` conserva la cadena stateless, orden de rutas públicas/bloqueadas, 401/403 y OAuth2 Resource Server; `JwtConfiguration` crea el decoder RS256 desde clave pública/issuer/audience externos; `JwtClaimsValidator` comprueba el contrato de claims existente. No se cambian rutas públicas, validación aceptada/rechazada, upstreams ni User Service.

La prueba HTTP `GatewayApplicationTests` ya cubre firma, issuer, audience, expiración, JWT válido, rutas protegidas/públicas y bloqueo interno. Se añadirá prueba unitaria directa solo para UUID `sub`, tipo, lista/tipos de permisos, `names`, `jti` y audience, sin repetir en HTTP toda esa matriz. Aceptación: las pruebas de Gateway existentes y la matriz del validador pasan con Java/Maven y dependencias actuales.
