# Guía de arranque local: backend y panel web

Ejecuta los pasos en este orden. Esta guía utiliza las bases de desarrollo locales y la configuración efectiva del repositorio; no necesita las bases temporales del runner de pruebas.

## 1. Abrir el proyecto y seleccionar Java

En cada terminal sitúate en la raíz del proyecto:

```bash
cd /home/robert/Projects/Integrador_II_Proyect
```

Gateway y Transaction requieren **JDK 25**. Account y Notification compilan para Java 21 y pueden ejecutarse con el JDK 25 instalado. Para usar el mismo JDK en los cuatro, selecciona en cada terminal:

```bash
export JAVA_HOME="$HOME/.sdkman/candidates/java/25.0.4-amzn"
export PATH="$JAVA_HOME/bin:$PATH"
java -version
```

Estas dos variables seleccionan la herramienta Java. Las conexiones, URLs y credenciales de desarrollo ya tienen valores predeterminados; no necesitas exportarlas en cada terminal. Si usas el IDE, selecciona JDK 25 y el directorio del módulo como directorio de trabajo.

User Service utiliza su entorno Python existente en `user_service/.venv/`. Si necesitas instalar las dependencias en ese entorno:

```bash
user_service/.venv/bin/python -m pip install -r user_service/requirements.txt
```

Se necesitan Docker con Compose, las claves RSA existentes de User y los modelos de `user_service/biometrics/models/`. Conserva el par RSA; no hace falta regenerarlo para arrancar.

## 2. Levantar la infraestructura

Primero revisa qué contenedores ya están activos:

```bash
docker ps -a --format 'table {{.Names}}\t{{.Status}}\t{{.Ports}}'
```

PostgreSQL pertenece al contenedor existente `postgres_db`; **no está definido en el Compose actual**. Si está detenido, inícialo:

```bash
docker start postgres_db
```

Después levanta Redis, Kafka y Kafka UI desde la raíz:

```bash
docker compose -f Services/docker-compose.yml config --quiet
docker compose -f Services/docker-compose.yml up -d --wait redis kafka kafka-ui
docker compose -f Services/docker-compose.yml run --rm --no-deps kafka-topics
```

La última instrucción prepara los topics y sus retenciones de forma reproducible. No borres volúmenes ni ejecutes `down -v` para reiniciar el entorno.

| Dependencia | Dirección para los procesos locales |
|---|---|
| PostgreSQL | `localhost:5432` |
| Redis | `localhost:6379` |
| Kafka | `localhost:9092` |
| Kafka UI | http://localhost:7070 |

Dentro de Docker, el listener de Kafka es `kafka:29092`; los procesos Java/Python que ejecutarás en el host usan `localhost:9092`.

## 3. Comprobar las bases y aplicar migraciones

Las cuatro bases ya existen en este entorno. Compruébalas:

```bash
docker exec postgres_db psql -U root -d postgres -c "SELECT datname FROM pg_database WHERE datname IN ('users_bank','account_service','transaction','notification_service') ORDER BY datname;"
```

Si estás preparando otra copia del entorno con el mismo contenedor y usuario de desarrollo, este bloque crea únicamente las bases que falten, sin borrar las existentes:

```bash
docker exec -i postgres_db psql -U root -d postgres -v ON_ERROR_STOP=1 <<'SQL'
SELECT format('CREATE DATABASE %I OWNER root', db)
FROM (VALUES ('users_bank'), ('account_service'), ('transaction'), ('notification_service')) AS requested(db)
WHERE NOT EXISTS (SELECT 1 FROM pg_database WHERE datname = requested.db)
\gexec
SQL
```

Aplica las migraciones de User y consulta su revisión:

```bash
(cd user_service && .venv/bin/python -B -m alembic upgrade head)
(cd user_service && .venv/bin/python -B -m alembic current)
```

Prepara los permisos existentes mediante el script idempotente del proyecto:

```bash
docker exec -i postgres_db psql -U root -d users_bank -v ON_ERROR_STOP=1 < Services/development-permissions.sql
```

Account, Transaction y Notification aplican **Flyway al arrancar**. Account y Transaction validan después el esquema con Hibernate; Notification utiliza JDBC. No ejecutes scripts para recrear tablas ni uses `alembic stamp` como sustituto de las migraciones.

## 4. Arrancar el backend en orden

Abre **seis terminales**, todas desde la raíz y con el JDK seleccionado en el paso 1. Ejecuta una fila por terminal y espera a que el proceso termine de arrancar antes de pasar al siguiente. Los comandos permanecen en primer plano.

| Orden / terminal | Proceso | Comando desde la raíz | Puerto / base |
|---|---|---|---|
| 1 | Account | `(cd account && ./mvnw spring-boot:run)` | `8082` / `account_service` |
| 2 | User Service | `(cd user_service && .venv/bin/python -B -m uvicorn main:app --host 127.0.0.1 --port 8000)` | `8000` / `users_bank` |
| 3 | Notification | `(cd notification && ./mvnw spring-boot:run)` | `8086` / `notification_service` |
| 4 | Relay de User | `(cd user_service && .venv/bin/python -B -m notifications.relay)` | Sin puerto HTTP / `users_bank` |
| 5 | Transaction | `(cd Transaction && ./mvnw spring-boot:run)` | `8083` / `transaction` |
| 6 | Gateway | `(cd gateway && ./mvnw spring-boot:run)` | `8080` / sin base |

Los servicios Spring seleccionan **dev por defecto** si no activas otro perfil. Su configuración está en `src/main/resources/application-dev.yml`. User y su relay comparten `user_service/config.py`, con prioridad del entorno explícito sobre `.env.local` (o `.env`) y los valores predeterminados de desarrollo.

El directorio del módulo es importante para resolver las rutas de claves públicas de Java. Los comandos de la tabla ya cambian al directorio correcto. La clave privada permanece en User.

También existe el helper opcional `./scripts/dev-start.sh account` (y `user`, `notification`, `relay`, `transaction`, `gateway`). Cada invocación arranca **un solo proceso** y carga los archivos locales existentes. Usa la tabla para arrancar directamente desde Maven/Uvicorn, o el helper como alternativa; no arranques ambos para el mismo servicio.

Para utilizar únicamente el panel administrativo bastan infraestructura, Account, User y Gateway. Notification y el relay son necesarios para los correos; Transaction, para el recorrido público de transferencias. El arranque completo anterior deja disponibles todos esos recorridos.

Notification está configurado para Resend real. Con Notification y el relay activos, los eventos reales de registro/activación y operaciones financieras pueden producir envíos. El comando técnico de prueba del paso 7 es independiente de esos eventos.

## 5. Comprobar el arranque

Desde otra terminal:

```bash
docker exec postgres_db pg_isready -U root -d users_bank
docker exec redis redis-cli ping
docker exec kafka-bank /opt/kafka/bin/kafka-topics.sh --bootstrap-server localhost:29092 --list
ss -ltnp '( sport = :8000 or sport = :8080 or sport = :8082 or sport = :8083 or sport = :8086 )'
```

Redis debe devolver `PONG`. Kafka debe listar `user.verification.requested`, `user.lifecycle.events`, `transfer.events` y `account.status.changed`. En los logs de Spring deben aparecer el puerto y el arranque completado, sin errores de Flyway/conexión; el relay debe continuar activo, sin errores de conexión a Kafka.

Comprueba las rutas de Gateway, que deben devolver HTTP 200:

```bash
curl -sS -o /dev/null -w '%{http_code}\n' http://localhost:8080/admin/
curl -sS -L -o /dev/null -w '%{http_code}\n' http://localhost:8080/docs
curl -sS -o /dev/null -w '%{http_code}\n' http://localhost:8080/openapi/user
curl -sS -o /dev/null -w '%{http_code}\n' http://localhost:8080/openapi/account
curl -sS -o /dev/null -w '%{http_code}\n' http://localhost:8080/openapi/transaction
```

Las APIs protegidas pueden devolver 401 sin JWT: eso no significa que el servicio no haya arrancado. Notification no tiene una API pública de envío ni se expone como documentación pública del cliente.

## 6. Abrir la web e iniciar sesión

1. Abre **http://localhost:8080/admin/**.
2. Inicia sesión con un administrador **activo** de User Service. El formulario utiliza correo y contraseña.
3. El administrador necesita `admins.read` para consultar y `users.status.manage` para editar, cambiar estados y hacer abonos de desarrollo. Un usuario normal no sirve como administrador.
4. Si aún no existe un administrador local, sigue el bloque **«Administrador de desarrollo»** de [admin-web.md](reports/admin-web.md#administrador-de-desarrollo): incluye el comando de consola que solicita sus datos y utiliza los servicios existentes. No hay registro público de administradores ni una contraseña predeterminada del panel.
5. Busca un usuario, abre su detalle y consulta sus productos. Para abonar, selecciona explícitamente el producto, introduce el importe y confirma titular/producto. El perfil dev actual habilita el sandbox; otros entornos conservan su configuración.
6. Cierra sesión con el botón del panel. Al recargar, tendrás que iniciar sesión de nuevo: el token solo se conserva en memoria.

La web está dentro de `gateway/src/main/resources/static/admin/`: **no necesita npm, compilación frontend ni otro servidor web**. No abras `index.html` como archivo local ni uses Live Server; las llamadas relativas `/api/user/...` y `/api/account/...` deben pasar por Gateway.

Para consultar contratos y probar otras operaciones abre **http://localhost:8080/docs**. Permite seleccionar User, Account o Transaction. Los prefijos externos son `/api/user`, `/api/account` y `/api/transaction`. Una transferencia del cliente se ejecuta mediante **Gateway → Transaction → Account**.

## 7. Pruebas opcionales, separadas del arranque

El recorrido administrativo automatizado usa bases exclusivas de pruebas y un navegador real; no prepara un administrador en la base local. Su comando y requisitos Firefox están en [el informe del panel](reports/admin-web.md#pruebas-y-repetición):

```bash
./scripts/account-e2e.sh admin
```

Para solicitar **un único correo técnico real**, cuando quieras probar Resend manualmente:

```bash
NOTIFICATION_ALLOW_REAL_EMAIL=1 ./scripts/account-e2e.sh resend
```

Este modo carga la configuración local de Notification y usa `NOTIFICATION_TEST_RECIPIENT`. Si conserva `delivered@resend.dev`, es una dirección técnica de Resend, no tu buzón personal. El modo `resend` no ejecuta registro, activación o transferencia. Un identificador del proveedor demuestra aceptación, no recepción final en el buzón. Más detalles en [resend-manual-test.md](reports/resend-manual-test.md).

## 8. Detener y resolver problemas habituales

- Detén tus procesos con **Ctrl+C**, preferiblemente en orden inverso: Gateway, Transaction, relay, Notification, User y Account. Puedes dejar la infraestructura Docker activa.
- **Puerto ocupado:** usa `ss` como en el paso 5 e identifica el proceso antes de arrancar otro. No termines procesos ajenos.
- **Java incompatible:** comprueba `java -version` en esa terminal; Gateway/Transaction necesitan 25.
- **Clave pública no encontrada:** ejecuta desde el directorio del módulo mediante los comandos de la tabla y comprueba que existe `user_service/keys/public.pem`.
- **Conexión o base inexistente:** comprueba `postgres_db`, sus bases del paso 3 y los valores efectivos de desarrollo. Revisa si una variable exportada o un perfil explícito está sustituyendo la configuración.
- **Panel visible pero sin datos:** comprueba User, el login y sus permisos; para productos/abonos también debe estar disponible Account. Si no hay usuarios, la tabla vacía es un resultado válido.
- **401:** vuelve a iniciar sesión. **403:** comprueba tipo de principal y permisos; no se resuelve convirtiendo un usuario normal en administrador en el navegador.
- **Abono no disponible:** comprueba `account.sandbox-credit.enabled` en el perfil que realmente está activo. Si se pierde la respuesta de un abono, consulta saldo/movimientos antes de decidir otro envío.

Revisión de esta guía: 04/12/2026. Se contrastaron comandos/configuración y se comprobó que los contenedores locales, las cuatro bases y los topics existen, con Redis respondiendo `PONG`. Esta actualización documental no arrancó los servicios ni ejecutó abonos o correos.
