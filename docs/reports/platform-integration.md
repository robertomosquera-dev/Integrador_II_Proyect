# Integración de plataforma

Estado: COMPLETO.

Entrada de documentación local: **http://localhost:8080/docs** (o el puerto de `GATEWAY_PORT`). GET redirige a `/swagger-ui/index.html`. Selector: User Service, Account y Transaction; documentos obtenidos en vivo desde `/openapi/user`, `/openapi/account` y `/openapi/transaction`. Sus servers son `/api/user`, `/api/account` y `/api/transaction`, respectivamente. No se copian especificaciones ni se exponen servidores/puertos internos en servers.

Para operar desde Swagger: seleccionar User Service, abrir `POST /auth/login/credentials/user` y enviar el contrato document/password/mac_id; copiar access_token a **Authorize / BearerAuth**; seleccionar Account o Transaction y ejecutar sus operaciones. `persistAuthorization=true` conserva la autorización al cambiar de documento y recargar la UI. No hay login propio, tokens en URLs ni sesiones en Gateway.

## Resultados A–G

| Escenario | Evidencia del recorrido real |
|---|---|
| A | Aprobado en Firefox real mediante WebDriver: login desde Swagger, token a Authorize, cambio de documento, Try it out con 200 en Account y Transaction y autorización conservada tras recarga. También se contrastan los tres JSON OpenAPI, servers relativos exactos, paths sin prefijos duplicados/internos, esquema único BearerAuth, multipart y esquemas de registro. |
| B | Registro multipart con foto/video legítimos, activación mediante código leído por la fixture exclusiva de pruebas, login credencial y facial reales. READY, una SAVINGS cero/PEN y repetición de login sin duplicar cuenta/producto/evento de estado. |
| C | El token del primer login real consulta `/api/user/users/me`, resumen/productos de Account y recientes de Transaction. El propietario persistido en Transaction coincide con sub; el receptor no ve la solicitud ni recientes del remitente. No se sustituye el token por uno fabricado. |
| D | Crédito sandbox autorizado de 1000; transferencia de 250 por Gateway → Transaction → Account, estado COMPLETED y consulta de solicitud. Saldos 750/250, historial y detalle DEBIT/CREDIT con el mismo operationId. Reciente con CIP/cuenta y nombre verificado en Account. |
| E | Replay idéntico: mismo resultado. Misma clave con importe 251: 409. Persisten dos movimientos y un evento financiero en Account, una solicitud y dos eventos de Transaction. Recientes idénticos antes/después, una sola entrada. |
| F | 401 sin token/inválido/expirado desde Gateway; 403 para usuario sin permisos y administrador en operaciones personales. Propiedad ajena denegada según contratos (Account 409, Transaction 404). Headers falsos no cambian propietario. Internas y POST directo de Account bloqueados con 403. Account y Transaction también rechazan acceso directo sin token o con token inválido, incluido token expirado. |
| G | Registro con Account detenido: PENDING; reinicio y login: READY, sin duplicados. Además se ejecutaron las 12 pruebas existentes de TransferFlowIT: incertidumbre, concurrencia, rollback local/outbox y recuperación, sin copiar esa matriz al recorrido. |

La fixture de permisos prepara un usuario sin asociaciones en la base aislada y obtiene su token mediante login real. La fixture de expiración invoca el emisor real de User Service con vigencia negativa, la misma clave y claims reales; no simula validadores ni usa ese token para demostrar C. Todo acceso que representa al cliente pasa por Gateway. Las excepciones son las comprobaciones negativas de acceso directo solicitadas y los sondeos técnicos de arranque. Las consultas persistentes de fixtures verifican códigos/conteos en bases exclusivas del runner.

## Cambios y compatibilidad

- Gateway: alias GET /docs bajo la política pública de documentación ya existente; configuración estándar de persistencia de autorización; bloqueo de POST `/api/account/transfers` y su variante con barra final antes del proxy.
- Account: ejecución `/transfers` oculta mediante `@Hidden`. El endpoint, sus cuatro campos HTTP, seguridad y ejecución interna para AccountClient permanecen vigentes. Las consultas públicas autorizadas se conservan.
- User Service: `HTTPBearer` declara `scheme_name=BearerAuth`, evitando el segundo esquema sin uso que aparecía en Authorize. Sin cambio de JWT, permisos o validadores.
- Runner: se amplió AccountUserSystem y su script existente para arrancar Transaction y separar comprobaciones de transferencia, seguridad, documentación y navegador en helpers. Se retiró del recorrido completo el registro positivo directo a User y la instrumentación de proxy que ya había caracterizado multipart. El modo `transaction` sigue disponible como smoke con JWT de pruebas; la evidencia A–G y del emisor real corresponde al comando sin argumentos. El helper de navegador se invoca dentro del mismo recorrido, sin dependencias Python nuevas ni otro runner.

Cambio público deliberado: los clientes deben iniciar transferencias en `/api/transaction/transfers` (incluye currency=PEN); POST `/api/account/transfers` ya no es una alternativa externa. El contrato interno Transaction → Account no cambió. RS256, issuer/audience/exp, sub UUID, principal_type, permissions, propiedad y reenvío de Authorization se conservan. Solo User Service recibe la ruta de clave privada; los otros tres procesos reciben la pública. No se cambiaron biometría, reglas financieras, entrega de eventos ni Kafka.

## Reproducción

Requisitos: JDK 25, Docker, `user_service/.venv` con las dependencias/modelos existentes y Firefox/geckodriver instalados. El script crea tres PostgreSQL 16 y Redis 7 temporal solo para User Service; genera claves/credencial interna de prueba y puertos libres, configura Flyway/validación Hibernate de los servicios Java y elimina únicamente sus procesos/contenedores. No escribe en bases de desarrollo.

Desde la raíz, el comando utilizado en esta máquina fue:

```sh
JAVA_HOME=/home/robert/.sdkman/candidates/java/25.0.4-amzn \
PATH=/home/robert/.sdkman/candidates/java/25.0.4-amzn/bin:$PATH \
MAVEN_ARGS=-o \
ACCOUNT_E2E_FACE="$PWD/docs/phone_true.jpeg" \
ACCOUNT_E2E_FACE_OTHER="$PWD/docs/phone_false.jpeg" \
ACCOUNT_E2E_FACE_THIRD_PERSON="$PWD/docs/phone_false_correlon.jpeg" \
ACCOUNT_E2E_LIVE_VIDEO="$PWD/docs/phone_video.mp4" \
ACCOUNT_E2E_GECKODRIVER=/snap/firefox/current/usr/lib/firefox/geckodriver \
ACCOUNT_E2E_FIREFOX=/snap/firefox/current/usr/lib/firefox/firefox \
./scripts/account-e2e.sh
```

Las rutas biométricas son archivos locales autorizados e ignorados por Git; pueden apuntar fuera del repositorio. `ACCOUNT_E2E_FACE_THIRD` se deriva del video si no se proporciona. `MAVEN_ARGS=-o` reutiliza el repositorio Maven local; puede omitirse si faltan dependencias. Las rutas de navegador son opcionales si geckodriver/Firefox son detectables en PATH.

Para despliegue/configuración manual, mantener los valores coincidentes de issuer/audience: User `ISSUER`, `AUDIENCE`, `USER_JWT_PRIVATE_KEY_PATH`, `USER_JWT_PUBLIC_KEY_PATH`; Gateway `GATEWAY_SECURITY_PUBLIC_KEY`, `GATEWAY_SECURITY_ISSUER`, `GATEWAY_SECURITY_AUDIENCE`; Account `ACCOUNT_JWT_PUBLIC_KEY`, `ACCOUNT_JWT_ISSUER`, `ACCOUNT_JWT_AUDIENCE`; Transaction `TRANSACTION_JWT_PUBLIC_KEY`, `TRANSACTION_JWT_ISSUER`, `TRANSACTION_JWT_AUDIENCE`. Spring recibe la clave pública como Resource, por ejemplo mediante una ruta `file:`. Configurar `USER_SERVICE_ROOT_PATH=/api/user`, las URLs `USER_SERVICE_URL`, `ACCOUNT_SERVICE_URL`, `TRANSACTION_SERVICE_URL`, las bases propias de cada servicio y Redis de User. El aprovisionamiento conserva `ACCOUNT_BASE_URL` y `ACCOUNT_INTERNAL_TOKEN`. Variables de conexión que configura el runner: User `DB_HOST`, `DB_PORT`, `DB_NAME`, `DB_USER`, `DB_PASSWORD`, `REDIS_HOST`, `REDIS_PORT`, `ACCESS_TOKEN_MINUTES`; Account (perfil de pruebas/dev) `DB_ACCOUNT_HOST`, `DB_ACCOUNT_PORT`, `DB_ACCOUNT_USERNAME`, `DB_ACCOUNT_PASSWORD`; Transaction `TRANSACTION_DB_URL`, `TRANSACTION_DB_USERNAME`, `TRANSACTION_DB_PASSWORD`. `GATEWAY_PORT`, `ACCOUNT_PORT` y `TRANSACTION_PORT` permiten cambiar los puertos locales. El runner asigna estas variables; no es necesario aportar credenciales de desarrollo. Ningún valor secreto se incluye aquí.

## Pruebas y commits

CDD/SDD: especificación previa en docs/specs/platform-integration.md, basada en contratos reales e informes anteriores. TDD: Gateway caracterizado con 14 pruebas; pruebas rojas reprodujeron /docs=401 y ejecución Account=202. La integración OpenAPI de Account falló por publicar /transfers y pasó tras ocultarlo. La prueba de User falló por el esquema HTTPBearer adicional y pasó tras unificarlo.

| Verificación | Resultado |
|---|---|
| Gateway pruebas afectadas, rojo → verde | Dos fallos esperados → 16 aprobadas |
| Account TransferControllerWebTest + PublicOpenApiIT, rojo → verde | 10 pruebas del controller aprobadas; documento rojo → 1 integración aprobada |
| User test_openapi_contract.py | 1 fallo esperado → 1 aprobada |
| Gateway `./mvnw clean verify` | 16 aprobadas, cero fallos/errores/omisiones |
| Account `./mvnw clean verify` | 184 Surefire + 91 Failsafe = 275 aprobadas, cero fallos/errores/omisiones |
| Regresiones User ejecutadas por el runner | 93 aprobadas, cero fallos/omisiones |
| Transaction `./mvnw -o failsafe:integration-test failsafe:verify -Dit.test=TransferFlowIT` | 12 aprobadas, cero fallos/omisiones |
| `./scripts/account-e2e.sh` | 1 recorrido aprobado en 186,9 s, cuatro procesos reales, cero fallos/errores/omisiones |

Las verificaciones Java completas se ejecutaron con JDK 25 y `MAVEN_ARGS=-o`, una vez por proyecto modificado. Transaction no cambió en este bloque. Hubo cuatro recorridos de desarrollo fallidos durante la preparación del helper de navegador: selección por valor incorrecto, apertura del contenedor en vez del botón y lectura de la cabecera de respuestas en vez de tbody (dos intentos). Los dos primeros aprobaron B–G antes del fallo; los siguientes detuvieron el recorrido antes de la recuperación. Se corrigieron esos selectores y las esperas de renderizado. No se omitió la verificación de interfaz ni se alteró la autenticación para resolverlos. La ejecución satisfactoria final incluye navegador y biometría reales: ninguna comprobación A–G fue omitida.

Commits: `1852fc1` Gateway y especificación; `f0f474e` contratos OpenAPI; `b681f19` recorrido conjunto y navegador; documentación final en el commit que contiene este informe. Se revisó staged antes de confirmar; el cambio previo del usuario en AccountService.java consiste en espacios y sigue fuera de los commits. No se incluyeron biometría, embeddings, claves, tokens, contraseñas ni configuraciones secretas. Sin push.

Limitaciones: el runner exige biometría autorizada y herramientas de navegador; no verifica entrega por Kafka ni otros microservicios. Account conserva su respuesta 409 para producto ajeno, conforme al contrato existente. No quedan limitaciones funcionales pendientes de los escenarios A–G.
