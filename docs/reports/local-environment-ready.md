# Entorno local de desarrollo preparado

Actualización: [development-defaults.md](development-defaults.md) documenta el arranque directo por módulo sin helper ni exports de aplicación.

Fecha: 2026-12-03. Estado: **LISTO PARA ARRANCAR Y PROBAR MANUALMENTE**. Se trabajó contra el PostgreSQL, Redis y Kafka locales existentes, no contra bases temporales del runner. Los cinco servicios y el relay independiente se dejaron en ejecución.

No se enviaron correos, no se ejecutó el modo `resend`, no se crearon usuarios/administradores y no se realizaron transferencias. Aceptación del proveedor y recepción en buzón siguen sin verificarse.

## Bases y migraciones aplicadas

| Base | Acción | Revisión final comprobada |
|---|---|---|
| `users_bank` | Reutilizada, sin borrar datos; Alembic ejecutado | `f124ab809e31` |
| `account_service` | Creada en `postgres_db`, propietario: usuario de desarrollo existente | Flyway `6`, seis migraciones aplicadas |
| `transaction` | Creada en el mismo PostgreSQL, con propietario de desarrollo | Flyway `2`, dos migraciones aplicadas |
| `notification_service` | Creada como base propia, con propietario de desarrollo | Flyway `3`, tres migraciones aplicadas |

Se obtuvieron las credenciales existentes desde la configuración del proyecto/contenedor sin mostrarlas. Se comprobaron conexiones TCP reales a las cuatro bases con ese usuario. El propietario puede aplicar migraciones en su base. No se recreó PostgreSQL ni se modificaron bases ajenas, volúmenes o credenciales del contenedor.

User pasó de `1060f6ca3061` a `f124ab809e31`; quedaron creadas las tablas `user_notification_outbox` y `device_change_requests`, incluido el identificador de generación. La segunda ejecución de `alembic upgrade head` no aplicó cambios. No se usó `stamp` ni se reconstruyó el esquema.

Account y Transaction arrancaron con `hibernate.ddl-auto=validate`. Notification utiliza JDBC, no Hibernate: Flyway validó sus tres migraciones. Las tablas de usuarios, solicitudes, ledger, outbox y entregas permanecieron vacías al comprobar el entorno.

La tabla local de permisos estaba vacía. Se cargaron **los siete nombres existentes del contrato**, sin añadir permisos nuevos, usuarios ni asignaciones, mediante `Services/development-permissions.sql`. Como esta tabla local no tenía una restricción única sobre el nombre, el script utiliza un bloqueo local breve y `NOT EXISTS`; repetirlo insertó cero filas. No se alteraron reglas de autorización.

## Configuración completada

- `user_service/.env.local`: se conservaron DB/JWT actuales y se completaron Redis, URLs, Kafka, raíz externa y dos credenciales internas distintas. Las credenciales académicas compartidas se incluyen según la autorización de este pedido; no se reproducen en este informe.
- `account/src/main/resources/application-dev.yml`: PostgreSQL local, puerto 8082, Kafka 9092, validación del esquema y publicación del outbox.
- `Transaction/src/main/resources/application-dev.yml`: conexión propia y parámetros JWT comunes del entorno académico.
- `notification/src/main/resources/application-dev.yml`: conexión local; configuración privada completa en `notification/.env.local`.
- `gateway/src/main/resources/application-dev.yml`: clave pública/issuer/audience del emisor existente.
- `scripts/dev-start.sh`: helper para **un proceso por invocación**, usando dotenv y perfiles existentes. Resuelve rutas desde su propia ubicación y cambia al directorio correcto del módulo. No crea infraestructura ni ejecuta otro runner.
- `.gitignore`: conserva fotos/videos/claves y excluye `.local/` para logs y PIDs.

El helper obtiene las credenciales DB y los parámetros comunes desde el dotenv de User, y los adapta a las variables ya utilizadas por cada servicio. La credencial interna de Account coincide con User; la de Notification coincide con User y es distinta de la anterior. Se reutiliza el par RSA existente. Las rutas de clave pública se calculan a partir de la raíz del proyecto; no hay una ruta `/home/robert` fijada en los perfiles compartidos. La clave privada no se exporta a los otros servicios.

**Resend está configurado**, con la clave indicada por el usuario, el remitente indicado y un receptor técnico no vacío. La clave permanece exclusivamente en `notification/.env.local`, ignorado y con permisos 0600; no se incorpora a Git. Al no existir un receptor previo, se eligió **`delivered@resend.dev`**, que **no es el buzón personal del usuario**.

Se comprobó el proceso real de Notification: su variable de clave coincide con el archivo privado y no existe `RESEND_URL` simulado. Además, un diagnóstico exclusivo del perfil dev confirmó desde Spring:

```text
resendKeyPresent=true senderPresent=true internalCredentialPresent=true realResendEndpoint=true
```

No imprime valores ni llama al proveedor. El helper elimina las variables de Resend para Account, Transaction, Gateway, User y relay, y solo carga el archivo privado en Notification. Se comprobó la ausencia de la clave en los otros JVM. Las pruebas automatizadas ordinarias no cargan ese archivo y conservan su frontera HTTP simulada.

Durante el cierre se detectó que una actualización del directorio de compilación había eliminado los recursos de `account/target/classes`, provocando un fallo de reinicio de desarrollo. El helper ahora usa la opción estándar `spring-boot.run.addResources=true` para cargar también `src/main/resources`; se reinició únicamente nuestro Account y se repitieron las comprobaciones. No se cambiaron contratos ni reglas de negocio.

## Procesos y comprobaciones reales

| Proceso/infraestructura | Resultado |
|---|---|
| Account `:8082` | Arrancado, Flyway/validación Hibernate correctos, acceso protegido sin JWT rechazado |
| User `:8000` | Arrancado, modelos biométricos cargados, Redis conectado, `/docs` HTTP 200 |
| Notification `:8086` | Arrancado, configuración Spring resuelta, Flyway correcto, documentación interna accesible con credencial y rechazada sin ella |
| Relay User | Proceso Python independiente activo, misma base `users_bank`, Kafka local configurado |
| Transaction `:8083` | Arrancado, Flyway/validación Hibernate correctos, acceso protegido sin JWT rechazado |
| Gateway `:8080` | Arrancado, `/docs` y los tres documentos disponibles |
| PostgreSQL `:5432` | Cuatro conexiones verificadas y revisiones consultadas |
| Redis `:6379` | `PONG` |
| Kafka `:9092` | Topics existentes; Notification con grupo `Stable`, cuatro consumidores |
| Kafka UI `:7070` | Contenedor existente conservado |

Se consultó el endpoint canónico interno de User con la credencial real: 404 para una identidad inexistente, 401 sin credencial; no se creó ningún destinatario. Las credenciales internas y los parámetros issuer/audience se compararon con los procesos activos sin imprimirlos. El aprovisionamiento no se ejecutó con datos válidos para evitar crear cuentas/eventos.

Gateway ofrece **http://localhost:8080/docs**. Sus documentos vivos respondieron HTTP 200 con estos servidores relativos:

- `/openapi/user` → `/api/user`.
- `/openapi/account` → `/api/account`.
- `/openapi/transaction` → `/api/transaction`.

Los tres conservan `BearerAuth`; no contienen rutas internas. Account no expone ejecución directa de transferencias en su documento público. Se verificaron HTTP/JSON; no se repitió un login interactivo ni el recorrido financiero del runner.

Los cuatro topics (`user.verification.requested`, `user.lifecycle.events`, `transfer.events`, `account.status.changed`) estaban vacíos antes de arrancar Notification. No se generaron mensajes para probarlos. La cola de entregas y los outbox siguieron vacíos: el arranque no constituye una prueba de correo ni transferencia.

## Comandos de uso posterior

La infraestructura Docker ya debe estar disponible. Abrir una terminal por proceso y ejecutar desde la raíz, en este orden:

```bash
./scripts/dev-start.sh account
./scripts/dev-start.sh user
./scripts/dev-start.sh notification
./scripts/dev-start.sh relay
./scripts/dev-start.sh transaction
./scripts/dev-start.sh gateway
```

Cada línea arranca solo ese proceso y permanece en primer plano. No ejecutarlas juntas en una única terminal esperando que cada una retorne. Actualmente ya están activos; comprobar el puerto antes de abrir otro proceso. Para detener una sesión manual usar Ctrl+C en su propia terminal, sin terminar procesos ajenos.

El relay usa exactamente `.venv/bin/python -B -m notifications.relay`, desde `user_service/`, como proceso independiente. Gateway/Transaction requieren JDK 25: el helper respeta `JAVA_HOME`, admite `JAVA25_HOME` y puede seleccionar el JDK 25 ya instalado con SDKMAN. Account/Notification utilizan el JDK disponible compatible con Java 21. No hacen falta exports repetidos de las variables de aplicación.

Los procesos iniciados durante esta preparación dejan sus logs y PIDs de lanzamiento en `.local/run/` (ignorado, permisos restringidos). Los PIDs del launcher Maven y del JVM de la aplicación pueden ser distintos. Para revisar puertos:

```bash
ss -ltnp '( sport = :8000 or sport = :8080 or sport = :8082 or sport = :8083 or sport = :8086 )'
```

Migración User ya aplicada; repetir es seguro:

```bash
(cd user_service && .venv/bin/python -B -m alembic upgrade head)
```

No ejecutar `down -v`, resetear esquemas ni volver a crear los contenedores para arrancar estos procesos.

## Siguiente prueba manual

Desde la raíz:

```bash
NOTIFICATION_ALLOW_REAL_EMAIL=1 ./scripts/account-e2e.sh resend
```

Ese modo envía **un único correo técnico** a `NOTIFICATION_TEST_RECIPIENT`, sin iniciar otros servicios ni utilizar fixtures. Con la configuración actual usa la dirección oficial técnica indicada arriba; para observar tu buzón personal, cambia ese campo en el archivo privado por tu dirección autorizada antes de ejecutarlo. Una respuesta satisfactoria y un identificador del proveedor acreditan aceptación, no recepción final.

Después puedes registrar tu usuario mediante Gateway con tu dirección y material biométrico autorizado, recibir el código, activarlo y recibir la bienvenida. El registro real será la primera creación de usuario de este entorno preparado. El recorrido de transferencia requiere además un receptor de pruebas y saldo financiado mediante el mecanismo de desarrollo autorizado; no se crearon identidades ni dinero durante esta preparación. Se mantiene Gateway → Transaction → Account.

**Bloqueos de configuración/arranque: ninguno observado al cierre.** Siguen pendientes por instrucción expresa las pruebas manuales de envío real, buzón, registro/activación y transferencia; no se presentan como resultados ya comprobados.

## Pruebas y commits

- 15 pruebas afectadas de configuración/helper/cliente aprobadas con HTTP simulado, sin Docker.
- 72 unitarias de Notification aprobadas con Docker inaccesible; ningún envío real.
- Tras ajustar los recursos del helper, sus cuatro pruebas afectadas volvieron a ejecutarse satisfactoriamente.
- `bash -n` para los scripts, revisión de ignore/permisos y staged antes de confirmar.
- Conexiones, migraciones y arranque de esta instalación local comprobados directamente, sin usar las bases temporales de AccountUserSystem.

Durante la preparación apareció el commit del usuario `9b8074e` (`test_flujo`), que incorpora la configuración preparada y sus cambios previos. Se conservó íntegro, sin reescribirlo ni revertir archivos. Los commits propios de cierre corrigen la carga de recursos del helper y añaden este informe; se consultan con `git log --oneline -- scripts/dev-start.sh docs/reports/local-environment-ready.md`. No se hizo push.
