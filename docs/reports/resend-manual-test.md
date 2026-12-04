# Preparación de pruebas manuales con Resend

Actualización posterior: las bases, migraciones y configuración local se completaron en [local-environment-ready.md](local-environment-ready.md). Este informe conserva la evidencia de la preparación anterior; no se ejecutó envío real.

Fecha: 2026-12-03. **No se enviaron correos reales** durante este trabajo. Aceptación de Resend y recepción en buzón siguen **no verificadas**. La integración Kafka previa se conserva: [informe](notification-integration.md), [contratos](../specs/notification-integration.md).

## 1. Correo técnico: solo Notification y Resend

Se creó `notification/.env.local`, ignorado por Git y con permisos `0600`. Su remitente es el indicado por el usuario:

```dotenv
RESEND_API_KEY=""
RESEND_FROM_EMAIL="LlamaBank <notificaciones@rbcode.xyz>"
NOTIFICATION_TEST_RECIPIENT=""
```

**Faltan la API key real y tu dirección de pruebas.** No estaban en el entorno ni se recibió un valor utilizable en este pedido. Completa ambos campos en un editor local; no los pegues en el chat, argumentos, informes o commits. La verificación del dominio fue aportada por el usuario; no se consultó Resend durante esta preparación.

El ejemplo versionado es [notification/.env.example](../../notification/.env.example). Si se prepara otra instalación: copiarlo a `.env.local` y ejecutar `chmod 600 notification/.env.local`. No sobrescribir un archivo privado ya configurado. Usar asignaciones `NOMBRE="valor"` compatibles con shell; no activar trazas `set -x` ni añadir comandos al archivo.

Desde la **raíz del repositorio**, con Java 21 o superior disponible:

```bash
NOTIFICATION_ALLOW_REAL_EMAIL=1 ./scripts/account-e2e.sh resend
```

Ese es el comando manual de envío; **no se ejecutó con configuración real**. Su comportamiento:

- Exige exactamente `NOTIFICATION_ALLOW_REAL_EMAIL=1` en el comando/entorno antes de cargar el archivo. No guardar esa autorización en `.env.local`.
- Carga automáticamente `notification/.env.local` únicamente en el modo `resend`. Si el archivo existe, sus asignaciones prevalecen sobre el entorno; si no existe, se utilizan las variables exportadas. Los campos vacíos se rechazan antes de Maven, indicando solo el nombre faltante.
- Elimina `RESEND_URL`. `RealResendAcceptanceIT` apunta explícitamente a `https://api.resend.com/emails`, con timeout de 10 s y una clave UUID de idempotencia. El transporte productivo conserva sus timeouts/reintentos actuales.
- Envía **un correo técnico** a `NOTIFICATION_TEST_RECIPIENT`; no usa direcciones de fixtures, códigos ni datos de clientes. No arranca User, Gateway, Account, Transaction, Kafka o PostgreSQL.
- Si el proveedor acepta, imprime únicamente su identificador técnico y advierte que la recepción no se verificó. No confundir aceptación HTTP con entrega/recepción final.

El modo técnico ya no exige JDK 25 de Gateway. Los modos conjuntos anteriores sí lo siguen exigiendo. No es necesario exportar la clave Resend en la terminal general: el script la limita al proceso de prueba de Notification. No cargar ese archivo en las terminales de los otros servicios.

## 2. Requisitos adicionales de los flujos de aplicación

El modo `resend` **no ejecuta** registro, activación, bienvenida ni transferencia. Para esos recorridos deben estar preparados y arrancados los seis procesos indicados abajo, incluyendo el relay independiente de User.

Estado local comprobado **solo mediante lecturas**:

- Kafka ya levantado: `kafka-bank`, host `localhost:9092`, Docker `kafka:29092`. Los cuatro topics requeridos están presentes. Kafka UI: http://localhost:7070.
- Redis existente: `localhost:6379`; PostgreSQL existente: `localhost:5432`. No se recreó, detuvo ni eliminó ningún contenedor, base o volumen.
- User tiene configuración DB/JWT en `user_service/.env.local`, base `users_bank`, y archivos de claves existentes. Faltan `ACCOUNT_BASE_URL`, `ACCOUNT_INTERNAL_TOKEN`, `NOTIFICATION_INTERNAL_TOKEN` y `KAFKA_BOOTSTRAP_SERVERS` en esa configuración. Redis usa sus defaults locales si no se indican variables.
- `users_bank` todavía no tiene `user_notification_outbox` ni `device_change_requests`: falta aplicar las migraciones de User antes del flujo de correo. **No se aplicaron migraciones** en este trabajo.
- No existen las bases previstas `account_service`, `transaction` y `notification_service` en el PostgreSQL consultado. Hace falta provisionar bases/usuarios propios autorizados y configurar sus credenciales, o indicar bases existentes equivalentes. No mezclar tablas en `users_bank` ni asumir credenciales por defecto.
- En el archivo privado de Notification siguen vacíos `SPRING_DATASOURCE_USERNAME`, `SPRING_DATASOURCE_PASSWORD` y `NOTIFICATION_INTERNAL_TOKEN`. Su URL sugerida apunta a su base propia `notification_service`; completarla si se elige otra conexión.

Por tanto, el correo técnico requiere solamente sus tres variables y acceso HTTPS. El recorrido de aplicación no está listo para arrancar hasta resolver esas bases, credenciales y migraciones.

| Proceso | Configuración necesaria antes de arrancar |
|---|---|
| User API | DB/JWT actuales; `ACCOUNT_BASE_URL=http://localhost:8082`; `ACCOUNT_INTERNAL_TOKEN` igual al de Account; `NOTIFICATION_INTERNAL_TOKEN` igual al de Notification; `USER_SERVICE_ROOT_PATH=/api/user` |
| User relay | Misma DB de User con la migración aplicada; `KAFKA_BOOTSTRAP_SERVERS=localhost:9092`. No necesita la clave Resend. |
| Account | DB exclusiva: `SPRING_DATASOURCE_URL`, `SPRING_DATASOURCE_USERNAME`, `SPRING_DATASOURCE_PASSWORD`; `ACCOUNT_JWT_PUBLIC_KEY=file:/ruta/absoluta/user_service/keys/public.pem`; `ACCOUNT_JWT_ISSUER`/`ACCOUNT_JWT_AUDIENCE` iguales a `ISSUER`/`AUDIENCE` de User; `ACCOUNT_INTERNAL_TOKEN`; `KAFKA_BOOTSTRAP_SERVERS=localhost:9092`; `ACCOUNT_OUTBOX_DISPATCH_ENABLED=true` |
| Transaction | `TRANSACTION_DB_URL`, `TRANSACTION_DB_USERNAME`, `TRANSACTION_DB_PASSWORD`; clave pública/issuer/audience en `TRANSACTION_JWT_PUBLIC_KEY`, `TRANSACTION_JWT_ISSUER`, `TRANSACTION_JWT_AUDIENCE`; `ACCOUNT_SERVICE_URL=http://localhost:8082`. Referencia: `Transaction/.env.example`; no se carga automáticamente. |
| Notification | Archivo privado completo: sus tres variables Resend, conexión PostgreSQL propia, credencial interna, `USER_SERVICE_URL=http://localhost:8000`, `KAFKA_BOOTSTRAP_SERVERS=localhost:9092`. No configurar `RESEND_URL` simulado. |
| Gateway | `GATEWAY_SECURITY_PUBLIC_KEY=file:/ruta/absoluta/user_service/keys/public.pem`, `GATEWAY_SECURITY_ISSUER`, `GATEWAY_SECURITY_AUDIENCE` concordantes con User; URLs de servicios abajo |

Las dos credenciales de servicio (`ACCOUNT_INTERNAL_TOKEN` y `NOTIFICATION_INTERNAL_TOKEN`) son independientes entre sí y de Resend/JWT. La clave privada RSA se queda en User. Configurar las variables de cada proceso en su propia terminal o gestor local; no poner credenciales nuevas en archivos versionados. En particular, **`user_service/.env.local` ya está versionado en el repositorio actual**: no agregar allí los nuevos secretos ni incluirlo en el commit de este trabajo. Usar variables externas para ellos.

## 3. Arranque manual desde la raíz

No hay un script persistente de arranque manual de toda la plataforma. Se reutilizan Uvicorn, Maven Wrapper y el relay existentes. `account-e2e.sh` sin argumento ejecuta el recorrido automatizado aislado, no una sesión manual persistente.

Para los proyectos Java de la plataforma se dispone localmente de JDK 25. En cada terminal Java, antes del comando correspondiente:

```bash
export JAVA_HOME="$HOME/.sdkman/candidates/java/25.0.4-amzn"
export PATH="$JAVA_HOME/bin:$PATH"
```

Completar previamente las variables de la tabla. Las credenciales DB/JWT no se inventan en estos comandos. Account/Transaction/Notification aplican sus migraciones Flyway al arrancar contra las bases que se les configuren; se requiere permiso para ello. Para User, el operador debe aplicar su migración en la base elegida **antes de arrancar API/relay**:

```bash
(cd user_service && .venv/bin/python -B -m alembic upgrade head)
```

Este comando de migración se documenta para ejecución manual; no se ejecutó. Con requisitos completos, usar una terminal por proceso:

**Account** — perfil de desarrollo existente, puerto 8082 y Kafka correcto (el default histórico del perfil es otro puerto; se sobreescribe expresamente):

```bash
SPRING_PROFILES_ACTIVE=dev ACCOUNT_PORT=8082 \
KAFKA_BOOTSTRAP_SERVERS=localhost:9092 ACCOUNT_OUTBOX_DISPATCH_ENABLED=true \
./account/mvnw -f account/pom.xml spring-boot:run
```

**User Service** — carga su DB/JWT mediante el dotenv existente; las credenciales internas deben estar en el entorno de esta terminal:

```bash
(cd user_service && \
 ACCOUNT_BASE_URL=http://localhost:8082 USER_SERVICE_ROOT_PATH=/api/user \
 .venv/bin/python -B -m uvicorn main:app --host 127.0.0.1 --port 8000)
```

**Relay User**, en otra terminal con la misma configuración DB:

```bash
(cd user_service && KAFKA_BOOTSTRAP_SERVERS=localhost:9092 \
 .venv/bin/python -B -m notifications.relay)
```

**Transaction**, puerto 8083:

```bash
ACCOUNT_SERVICE_URL=http://localhost:8082 TRANSACTION_PORT=8083 \
./Transaction/mvnw -f Transaction/pom.xml spring-boot:run
```

**Notification**, puerto 8086. Spring recibe variables de entorno; no lee `.env.local` automáticamente. Se usa la misma carga de variables que el modo técnico, en un subshell propio para no pasarlas a los otros procesos:

```bash
(
  set -a
  source notification/.env.local >/dev/null 2>&1 || {
    echo 'No se pudo cargar la configuración local de Notification' >&2
    exit 2
  }
  set +a
  unset RESEND_URL
  cd notification
  exec ./mvnw spring-boot:run
)
```

Arrancarlo con credenciales reales habilita el despacho normal de intenciones pendientes: hacerlo únicamente con datos/destinatarios de pruebas autorizados. `NOTIFICATION_TEST_RECIPIENT` limita el **correo técnico**; no redirige los correos del flujo de aplicación, que usan el propietario canónico consultado en User.

**Gateway**, puerto 8080:

```bash
USER_SERVICE_URL=http://localhost:8000 ACCOUNT_SERVICE_URL=http://localhost:8082 \
TRANSACTION_SERVICE_URL=http://localhost:8083 GATEWAY_PORT=8080 \
./gateway/mvnw -f gateway/pom.xml spring-boot:run
```

Estas instrucciones no arrancan/reconfiguran Kafka, PostgreSQL o Redis. La interfaz de cliente es **http://localhost:8080/docs**. Notification sigue siendo interno y sus endpoints manuales permanecen deshabilitados; no se añade una API pública de envío.

## 4. Registro, bienvenida y transferencia manual

1. **Registro y código.** En Swagger de Gateway seleccionar User Service, `POST /api/user/auth/register/user`. Completar `request` con nombre/apellidos, **tu dirección de pruebas**, teléfono, documento, contraseña y dispositivo conforme al esquema vigente; aportar foto y video de prueba de vida autorizados en `face` y `face_video`. Se conservan las verificaciones biométricas. Guardar el `id` recibido. User persiste el código y su vencimiento; relay → Kafka → Notification envía a esa dirección canónica. Si el código vence, usar `POST /api/user/auth/users/{user_id}/activation-code`; no editar la DB ni generar el código desde Notification.
2. **Activación y bienvenida.** Usar el código recibido en `PATCH /api/user/auth/users/{user_id}/verify?code=…` desde Swagger. No copiar el código en informes/logs. La activación emite una bienvenida. Repetir activación o login no debe producir otra. Esta prueba necesita User, relay, Kafka, Notification, DBs y Resend; Account/Gateway permiten además confirmar el aprovisionamiento `READY` en el recorrido público.
3. **Autenticación/aprovisionamiento.** Login real de User con documento, contraseña y el mismo `mac_id`; respetar desafíos actuales. Copiar su access token a `Authorize` de Swagger. `READY` requiere Account disponible, misma credencial interna y permisos existentes; ante `PENDING`, resolver esa conexión y volver a iniciar sesión. Consultar `GET /api/account/accounts/me/summary` y `GET /api/account/products` con ese mismo token.
4. **Transferencia.** Requiere además Transaction, un receptor de pruebas autorizado con producto activo, permisos personales `users.read`/`users.update` y saldo suficiente. Para financiar solo en desarrollo, el mecanismo existente es `POST /api/account/admin/products/{productId}/credit` con admin autenticado y permiso `users.status.manage`, habilitado por el perfil dev. No se crea admin, se asignan permisos ni se modifica el ledger mediante SQL en esta preparación. Si no hay admin autorizado, esa financiación sigue pendiente.
5. Consultar el receptor con `GET /api/account/products/destinations/{cip}`. Ejecutar **`POST /api/transaction/transfers`**, con `Idempotency-Key` nueva, `productAccountNumber` de 16 dígitos (el `cardNumber` del producto propio), `destinationCip`, `destinationAccountNumber` confirmado por Account, importe positivo de prueba, `currency=PEN` y descripción opcional. Consultar la solicitud hasta `COMPLETED`; no saltarse Transaction mediante Account.
6. Verificar saldo/ledger/historial y `GET /api/transaction/transfers/recipients/recent`. Account produce el aviso con `operationId` al remitente; no se envía otro desde Transaction ni un aviso al receptor. Repetir la misma clave/contenido conserva resultado, dinero y una entrega lógica. Revisar metadatos `status`/`provider_message_id` de Notification sin volcar HTML/códigos; `SENT` acredita aceptación, y la recepción se confirma entrando en tu buzón.

Para el código no hace falta financiar un producto ni disponer de un admin. Para la transferencia sí hacen falta saldo, receptor válido y todos los procesos financieros. El modo `resend` solo comprueba el correo técnico y no acredita ninguno de esos recorridos completos.

## 5. Verificación realizada y entrega

Primero se añadieron pruebas del comando: tres fallaron con el comportamiento anterior (archivo no cargado/JDK, diagnóstico de variable faltante y aceptación indebida de opt-in `0`). Tras el ajuste mínimo quedaron aprobadas. No cambiaron plantillas, contratos Kafka, reglas financieras, JWT ni el cliente HTTP productivo.

Comando final ejecutado desde la raíz, con Resend HTTP **simulado** y Docker inaccesible para las unitarias:

```bash
env -u NOTIFICATION_ALLOW_REAL_EMAIL DOCKER_HOST=unix:///nonexistent-unit-tests \
./notification/mvnw -o -f notification/pom.xml \
-Dtest=ResendCommandTest,EmailServiceTest,RealResendAcceptanceIT test
```

Resultado: **11 pruebas aprobadas, 1 prueba real omitida**, cero fallos. Se comprobó carga local y aislamiento de otros modos, Java 21, opt-in exacto, eliminación del override, errores sin contenido del archivo, resolución de variables por Spring, mismo cuerpo/clave de idempotencia, 429/5xx/permanentes y timeout finito. La prueba real se seleccionó únicamente para comprobar que permanece deshabilitada sin opt-in; no hubo llamada a Resend. Los tests normales no cargan el archivo privado y conservan su proveedor HTTP simulado.

También pasaron `bash -n scripts/account-e2e.sh` y las comprobaciones de ignore/permisos. Kafka se consultó solo para metadatos; PostgreSQL, solo con sesión de lectura. No se ejecutó el recorrido conjunto ni verificaciones completas ajenas al ajuste, no se aplicaron migraciones ni se arrancó un dispatcher real.

El commit de este informe agrupa ajustes, ejemplos y pruebas; identificable con `git log --oneline -- docs/reports/resend-manual-test.md`. Los cambios previos de espacios en `AccountService` y la evaluación sin versionar se conservan fuera. No se versiona `.env.local`, ninguna clave/credencial, fotos o videos; no se hace push.
