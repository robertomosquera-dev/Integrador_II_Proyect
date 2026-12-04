# Integración Notification con User Service y Account

Fecha: 2026-12-03, America/Lima. Especificación: [notification-integration.md](../specs/notification-integration.md). Se revisaron el código real, la evaluación previa y los contratos/informes de plataforma; las propuestas de la evaluación no se trataron como código existente.

## Estado y evidencia

| Dimensión | Resultado |
|---|---|
| Integración Kafka | **COMPLETA para los recorridos comprobados**. Outbox User/Account, broker real, consumo persistente y cola PostgreSQL real. Publicación/consumo también comprobados contra el Compose. |
| Pruebas reproducibles | **APROBADAS**. Cinco procesos reales, cuatro PostgreSQL aislados, Redis de User y Kafka reales. Solo la frontera HTTP de Resend se simula. |
| Envío real por Resend | **PENDIENTE**. No están configuradas `RESEND_API_KEY`, `RESEND_FROM_EMAIL` ni `NOTIFICATION_TEST_RECIPIENT`. Cero envíos reales y ningún identificador real de aceptación. |
| Recepción final en buzón | **NO VERIFICADA**. La aceptación HTTP, incluso real, no acredita recepción. |

La entrega global permanece **INCOMPLETA respecto de la evidencia del proveedor real y del buzón**. No se presenta el servidor HTTP de pruebas como Resend real.

## Responsabilidades y contratos

- User Service genera/persiste/vence/valida códigos y confirma la activación. Añade la intención al outbox **en la misma transacción**; una indisponibilidad de ese almacenamiento revierte registro/activación. La regeneración tiene otro identificador de generación. La activación bloquea brevemente la fila de usuario para evitar bienvenidas concurrentes duplicadas; login y aprovisionamiento no producen bienvenida.
- El proceso separado `python -B -m notifications.relay` reserva con lease y token, publica fuera de la transacción y marca publicado solamente tras confirmación de Kafka. Conserva `eventId` al fallar/reiniciar. Purga el contenido de códigos al confirmar publicación o al vencer, incluso si Kafka no está disponible.
- El cambio de dispositivo conecta el punto existente de generación del código; conserva hashes, vencimientos y verificaciones. No se creó otro flujo ni una regeneración inexistente.
- Account conserva ledger/outbox financieros atómicos y su relay existente. Es el único productor del aviso de transferencia al remitente. Transaction conserva su contrato, recuperación e idempotencia y no produce otro correo.
- Notification mantiene `com.bup.notification`, seis plantillas/parciales, inbox, cola y frontera Resend. Listeners validan/persisten; servicios coordinan; repositorio concentra SQL; clientes hacen HTTP; plantillas renderizan. Reserva y confirmación usan transacciones cortas entre beans. Ninguna llamada a User/Resend mantiene la transacción de la reserva.

| Productor → consumidor | Topic | Tipo / versión | Identidad lógica de entrega |
|---|---|---|---|
| User → Notification | `user.verification.requested` | `USER_VERIFICATION_CODE_REQUESTED` / 1; `purpose=ACTIVATION` o `DEVICE_CHANGE` | challengeId + purpose + userId |
| User → Notification | `user.lifecycle.events` | `USER_ACTIVATED` / 1 | activationId + userId |
| Account → Notification | `transfer.events` | `TRANSFER_COMPLETED` / 2 | operationId + tipo + propietario |
| Account → Notification | `account.status.changed` | `ACCOUNT_STATUS_CHANGED` / 2 | eventId + tipo + propietario |

La matriz completa de campos, plantilla, destinatario y vigencia está en la especificación. Account conserva su objeto plano, `date` legacy y campos financieros; v2 añade `occurredAt` con offset y `correlationId`. Se conserva lectura explícita de v1 usando `NOTIFICATION_LEGACY_ZONE=America/Lima` por defecto, nunca reinterpretando silenciosamente LocalDateTime como UTC. `source`/`destination` son **CIP**, así figuran en comentarios y correos. `operationId` aparece en el aviso. Se muestran hasta cuatro decimales, incluido `0.0001`, fechas con zona, campos opcionales y escape HTML.

El destinatario viene de `GET /internal/notifications/recipients/{userId}` de User, con `X-Notification-Token` independiente. Para códigos se añaden `purpose` y `challenge_id`, sin poner el código en esa URL. User comprueba propietario, generación, uso, sustitución y vencimiento. Notification no usa direcciones del evento/cliente para escoger destinatario. El cambio administrativo envía al propietario aunque el administrador aporte su propia dirección en el header legacy; no se altera ese contrato HTTP de Account. La apertura con `previousStatus=null` queda recibida/suprimida y no genera otra bienvenida.

## Seguridad, recuperación y retención

Los endpoints manuales de Notification están deshabilitados por defecto. Requieren perfil `dev`, `notification.manual.enabled=true` y credencial interna. No se usan en producción ni en el recorrido conjunto. Gateway deniega `/api/notification/**`, `/openapi/notification` y las rutas internas; la documentación pública sigue incluyendo solamente User, Account y Transaction. La documentación operativa de Notification (`/docs`, `/scalar`, `/v3/api-docs`) exige la credencial interna.

El camino público sigue siendo **Gateway → Transaction → Account**. Se conservaron las comprobaciones de JWT real emitido por User, propiedad, bloqueo de rutas internas y bloqueo de ejecución directa por Account desde Gateway. No se cambiaron reglas financieras, permisos, biometría ni verificaciones de dispositivo.

Kafka reconoce cada registro después de persistir la intención o su diagnóstico. JSON inválido/null, versión/tipo y campos obligatorios inválidos se diagnostican sin guardar contenido sensible. Si PostgreSQL falla, también al guardar el diagnóstico, el error se propaga; el handler no descarta el registro al agotar un contador. Repetir transporte tras persistir no crea otra entrega lógica.

El dispatcher usa `SKIP LOCKED`, lease recuperable (60 s por defecto) e identificador de intento. Un worker antiguo no sobrescribe la reserva siguiente. Se congelan destinatario y JSON completo de Resend antes de enviar, con clave estable basada en el id de entrega. Los códigos consultan su vigencia nuevamente en cada intento, aunque ya haya cuerpo congelado. Si cambia la dirección canónica de un código congelado, se suprime en lugar de modificar la entrega. User no disponible deja el código pendiente solamente dentro de su vigencia.

Resend utiliza timeouts finitos (5 s por defecto), backoff, máximo de intentos (10 por defecto), distinción de 429/5xx/408/timeouts frente a errores permanentes y `Retry-After` numérico o HTTP-date. Se mantuvo `EmailService` como frontera; su transporte HTTP explícito permite controlar esos límites/headers sin reflexión sobre el SDK. Los errores locales no se reclasifican como errores del proveedor; una confirmación local fallida tras aceptación externa se recupera con la misma clave/cuerpo.

- `SENT` significa **solicitud aceptada por el proveedor**, no correo recibido.
- Resend deduplica durante 24 horas. Fuera de esa ventana, una aceptación incierta puede producir duplicados. No hay garantía «exactamente una vez» entre Kafka, PostgreSQL y Resend.
- Código/HTML/JSON del proveedor: purga al terminar o detectar vencimiento; barrido cada 60 s. No heredan la retención informativa. User outbox tampoco conserva el código después del ack/expiración.
- Contenido informativo, dirección y asunto: 30 días. Metadatos mínimos/tombstones de deduplicación: 365 días. Replays más antiguos quedan fuera de esa garantía. La migración suprime pendientes legacy duplicados y conserva una clave financiera lógica; filas sin identidad verificable no se envían.
- Kafka: códigos 5 minutos, resto 7 días; segmentos de 60 s y revisión de retención cada 10 s en Compose. La eliminación física depende del mantenimiento del broker. Recuperación no significa retención ilimitada de eventos si el consumidor permanece detenido más que esa política.
- Existe una carrera entre la última comprobación de vigencia y la aceptación externa. Un código puede usarse/vencer entre ambas; no se promete revocar un correo ya aceptado.

Los logs de aplicación/runner no registran payloads, códigos ni credenciales. Se ocultan parámetros SQL de User y query strings del access log de Uvicorn; las regresiones sensibles informan solamente metadatos del fallo. No se versionan fotos, videos, claves, tokens ni códigos operativos.

## Compose y configuración externa

Se incorporó el fragmento confirmado por el usuario en `Services/docker-compose.yml`: `apache/kafka:3.7.0`, KRaft de un nodo, `kafka-bank`, `kafka-ui-bank`, `provectuslabs/kafka-ui:latest`, cluster UI `local-bank` y reinicio `unless-stopped`. Se añadió volumen propio persistente, healthcheck, readiness de UI y creación/reconfiguración reproducible de topics. Account conserva dos particiones por topic y User una; no se reducen particiones existentes.

- Procesos en host: `KAFKA_BOOTSTRAP_SERVERS=localhost:9092` (o el valor elegido de `KAFKA_PORT`, por defecto 9092).
- Procesos dentro de la red Compose: `KAFKA_BOOTSTRAP_SERVERS=kafka:29092`.
- Kafka UI: **http://localhost:7070**. Comprobada respuesta HTTP 200; no se afirma una exploración interactiva de Kafka UI.
- El Compose encontrado contenía Redis y no una definición PostgreSQL. No se añadió/recreó PostgreSQL ajeno ni se modificaron credenciales/volúmenes de Redis. Notification usa su propia base mediante configuración; el runner crea un PostgreSQL exclusivo y descartable para ella.

```bash
docker compose -f Services/docker-compose.yml config --quiet
docker compose -f Services/docker-compose.yml up -d --no-deps --wait kafka kafka-ui
docker compose -f Services/docker-compose.yml run --rm --no-deps kafka-topics
```

Estos comandos se ejecutaron satisfactoriamente. Se publicó/consumió un registro técnico desde el host con `kafka-python` contra `localhost:9092`, además del recorrido real interno del runner. Su topic temporal se eliminó después. No se ejecutó `down -v`; solo se recrearon Kafka/UI propios para aplicar el fragmento confirmado. PostgreSQL/Redis ajenos permanecieron en ejecución.

| Ámbito | Variables requeridas, sin valores secretos |
|---|---|
| User existente | DB/Redis/JWT/biometría y aprovisionamiento actuales, sin cambios de contrato |
| User relay | Las mismas variables DB de User; `KAFKA_BOOTSTRAP_SERVERS` |
| User y Notification | `NOTIFICATION_INTERNAL_TOKEN`: credencial externa independiente de JWT y de la credencial de aprovisionamiento Account |
| Account | `KAFKA_BOOTSTRAP_SERVERS`; `ACCOUNT_OUTBOX_DISPATCH_ENABLED=true` para publicar (el relay está habilitado por defecto) |
| Notification | `SPRING_DATASOURCE_URL`, `SPRING_DATASOURCE_USERNAME`, `SPRING_DATASOURCE_PASSWORD` hacia su base exclusiva; `USER_SERVICE_URL`; `KAFKA_BOOTSTRAP_SERVERS`; `NOTIFICATION_PORT` opcional, por defecto 8086 |
| Resend real | `RESEND_API_KEY`, `RESEND_FROM_EMAIL` autorizado, `NOTIFICATION_TEST_RECIPIENT` explícitamente autorizado; no usar direcciones de fixtures reales |
| Límites opcionales | `NOTIFICATION_DELIVERY_POLL_MS`, `NOTIFICATION_DELIVERY_MAX_ATTEMPTS`, `NOTIFICATION_DELIVERY_LEASE`, `NOTIFICATION_HTTP_TIMEOUT`, `NOTIFICATION_LEGACY_ZONE`, `NOTIFICATION_KAFKA_GROUP`, `PLATFORM_NAME`, `SUPPORT_EMAIL` |
| Desarrollo reproducible | `RESEND_URL` solo para apuntar a la frontera HTTP simulada del runner |

Para desplegar User se instala `user_service/requirements.txt` en su entorno existente (adaptador añadido: `kafka-python==3.0.13`, comprobado con Python 3.14.4), se aplica `alembic upgrade head` contra su base autorizada y se ejecuta el relay como proceso independiente desde `user_service/`. Se probó la migración nueva en PostgreSQL aislado, con y sin la tabla histórica de cambio de dispositivo. No se aplicaron migraciones contra bases de desarrollo. Notification aplica Flyway V1–V3 al arrancar; no comparte tablas con otros servicios.

## Repetir la verificación

Requiere Docker, Python/venv existente con dependencias instaladas y JDK 25 para Gateway/Transaction (Account/Notification compilan para Java 21). El runner existente administra sus contenedores aislados, procesos, credenciales de prueba temporales y limpieza. No necesita el Kafka del Compose.

Configurar previamente las rutas externas autorizadas `ACCOUNT_E2E_FACE`, `ACCOUNT_E2E_FACE_OTHER`, `ACCOUNT_E2E_FACE_THIRD_PERSON` y `ACCOUNT_E2E_LIVE_VIDEO`. La captura secundaria `ACCOUNT_E2E_FACE_THIRD` es opcional; el script la deriva temporalmente del video autorizado. Configurar `JAVA_HOME` al JDK 25 y añadir su `bin` a `PATH`. Para Firefox se utilizaron `ACCOUNT_E2E_GECKODRIVER=/snap/firefox/current/usr/lib/firefox/geckodriver` y `ACCOUNT_E2E_FIREFOX=/snap/firefox/current/usr/lib/firefox/firefox`.

Comando exacto del recorrido, desde la raíz con esas variables ya exportadas:

```bash
MAVEN_ARGS=-o ./scripts/account-e2e.sh
```

La opción `-o` fue posible con dependencias Maven ya disponibles; puede omitirse en una instalación inicial. No se requieren ni utilizan credenciales de Resend real para este recorrido. La opción existente `./scripts/account-e2e.sh transaction` se conserva para el recorrido acotado previo; no sustituye la prueba conjunta de Notification.

Comandos finales ejecutados desde la raíz (JDK indicado arriba):

```bash
./notification/mvnw -o -f notification/pom.xml clean verify
./account/mvnw -o -f account/pom.xml clean verify
./gateway/mvnw -o -f gateway/pom.xml clean verify
./Transaction/mvnw -o -f Transaction/pom.xml -Dtest=NoUnit -Dsurefire.failIfNoSpecifiedTests=false -Dit.test=TransferFlowIT verify
```

Una verificación completa final por proyecto Java modificado; Transaction no cambió y se ejecutó su matriz afectada de recuperación. El runner ejecuta también las regresiones User sobre PostgreSQL/Redis aislados. Unitarias de Notification se comprobaron sin Docker durante el desarrollo (`DOCKER_HOST=unix:///nonexistent-unit-tests ./notification/mvnw -o -f notification/pom.xml test`, 55 en ese punto); el cierre amplió el total a 62, todas bajo Surefire. Los `*IT` están en Failsafe, incluido el antiguo smoke y `DeliveryFlowIT`; no se ejecutan dos veces en el ciclo normal.

Envío técnico real, exclusivamente opt-in y **no ejecutado por falta de las tres variables del proveedor**:

```bash
NOTIFICATION_ALLOW_REAL_EMAIL=1 ./scripts/account-e2e.sh resend
```

Este modo usa la misma entrada de scripts y envía **un** correo técnico a `NOTIFICATION_TEST_RECIPIENT`, sin usuarios de fixtures ni códigos. Comprueba aceptación real del transporte e informa solo el id técnico del proveedor; por sí solo no acredita todo A–G con Resend real ni recepción en bandeja.

## Resultados de pruebas y recorridos

| Verificación final | Resultado real |
|---|---|
| Notification `clean verify` | 62 unitarias aprobadas; 14 integraciones aprobadas; 1 integración real opt-in omitida. Cero fallos. |
| Account `clean verify` | 184 pruebas Surefire + 91 Failsafe aprobadas. Cero fallos/omisiones. |
| Gateway `clean verify` | 17 aprobadas. Cero fallos/omisiones. |
| Transaction `TransferFlowIT` | 12 aprobadas. Cero fallos/omisiones; incluye resultados inciertos y recuperación previa. |
| User, regresiones del runner | 102 aprobadas, sin filtros de exclusión. Incluyen activación, dispositivo, biometría, permisos, JWT, aprovisionamiento, outbox y migración. |
| AccountUserSystem conjunto | 1 recorrido aprobado, 154.3 s; finalizó 19:49:18 -05:00. Swagger Firefox real aprobado. |
| Compose | Config válida; Kafka saludable; topics configurados; Kafka UI HTTP 200; publicación/consumo real desde host aprobados después de aplicar el fragmento confirmado. |

| Escenario Notification | Evidencia reproducible |
|---|---|
| A. Registro/código/activación/bienvenida | Registro HTTP multipart real vía Gateway; correo simulado contiene exactamente el código y vencimiento persistidos. Activación repetida conserva una bienvenida; login/aprovisionamiento no la duplican. |
| B. Regeneración | Notification inicialmente detenido; se regenera por el endpoint existente. Generación anterior recibida y SUPPRESSED, nueva vigente enviada. No se imprimen códigos. |
| C. Dispositivo | Login desde dispositivo nuevo, solicitud existente, código recibido en la frontera de pruebas y confirmación real; login posterior válido. |
| D. Transferencia | Gateway → Transaction → Account real; saldos/ledger/historial/detalle/destinatarios recientes y operationId conservados. Un correo al remitente producido por Account; cero al receptor. |
| E. Estado | Cambio administrativo real con dirección del administrador en header legacy; correo al propietario canónico, cero al administrador. Apertura inicial suprimida. |
| F. Replay/Kafka | Replay HTTP y conflicto por importe no agregan dinero/movimientos/eventos. Repetición Kafka, también con otro eventId de transporte, reconoce offset y conserva una entrega lógica por operationId. |
| G. Caídas/reinicio | Relay User detenido al persistir una intención y recuperado al reiniciar; Kafka pausado y Notification detenido durante transferencia confirmada; reanudación/reinicio recupera el aviso sin repetir dinero. Se mantiene PENDING → READY del aprovisionamiento al detener/reiniciar Account. |

Además, las integraciones cubren PostgreSQL no disponible al insertar, Kafka real reintentando sin descartar, nulidad/JSON inválido/versiones, deduplicación, reservas concurrentes, lease vencido, worker antiguo, cuerpo/clave estables, fallo local tras aceptación externa, purga sensible y migración legacy. Unitarias cubren 429/5xx/timeout/permanentes, renderizado/escape y reglas aisladas de vigencia/reintento; el recorrido conjunto consulta User real. No se simuló HTTP entre microservicios, JWT, persistencia ni ejecución financiera.

CDD/SDD/TDD: la especificación se creó antes de implementar. Se caracterizó Notification existente; las pruebas rojas evidenciaron JSON null, pérdida de cuatro decimales, falta del productor User, versión temporal de Account, bloqueo externo de Notification y duplicados pendientes legacy. Luego se corrigió lo necesario. Fallos intermedios del runner fueron supuestos globales de limpieza en pruebas nuevas y un identificador de dispositivo de prueba que excedía el límite existente; se corrigieron fixtures/aserciones, sin relajar reglas de producción. Todos los fallos afectados quedaron resueltos en el cierre; no se cuentan ejecuciones con filtros de depuración como prueba final.

## Commits y cambios previos

- `97f8ea2` — Compose inicial y especificación previa de contratos.
- `e568abc` — Notification existente revisado e incorporado a Git, capas, consumo durable, reservas, Resend y pruebas.
- `f0269d2` — Fragmento Compose confirmado, particiones y retenciones reproducibles.
- `9aeff24` — Outbox/relay User, consulta interna, contratos Account v2 y bloqueo externo de Notification.
- `1e15117` — Extensión del runner existente y diagnóstico seguro de regresiones.
- El commit documental final incorpora este informe; se identifica con `git log --oneline -- docs/reports/notification-integration.md`.

Los cambios de espacios previos en `AccountService.getSummary()` se conservaron fuera de los commits. La evaluación previa `docs/reports/notification-integration-assessment.md` permanece sin versionar como estaba al iniciar. Se revisaron los staged antes de cada commit; no se hizo push.

Pendientes: configurar credencial/remitente/buzón de pruebas autorizado para obtener evidencia real de Resend, y comprobar recepción por un mecanismo de buzón/entrega autorizado. No se realizó prueba interactiva de Kafka UI ni se promete entrega sin límite de retención, revocación de correos aceptados o exactamente una vez. Fraude, push/SMS, preferencias, bandeja, otros microservicios y nuevas APIs públicas permanecen fuera del alcance.
