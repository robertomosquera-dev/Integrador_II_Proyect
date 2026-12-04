# Configuración predeterminada de desarrollo

Fecha: 2026-12-03. **Configuración efectiva completada y arranque local comprobado**, sin el helper y sin variables de aplicación exportadas. Se conservan datos y migraciones. No se enviaron correos ni se generaron usuarios o transferencias.

Los cuatro proyectos Spring tienen `spring.profiles.default: dev` en su `application.yaml`. Los defaults locales están en `application-dev.yml`, no en archivos de ejemplo. Un perfil activo explícito sustituye al predeterminado; `dev` no se añade a `test` o `docker`.

## Arranque individual

Ejecutar cada comando desde la raíz, en una terminal independiente. En el IDE seleccionar como directorio de trabajo **el directorio del módulo**, con el JDK del proyecto; no configurar variables de aplicación. Se comprobó con JDK 25 seleccionado para Maven (Gateway/Transaction requieren 25; Account/Notification admiten Java 21 o superior). La selección del JDK es un requisito de herramientas, no una configuración de la aplicación.

| Servicio | Archivos efectivos | Perfil | Base / puerto HTTP | Dependencias para operar | Comando directo | Resultado local |
|---|---|---|---|---|---|---|
| User API | `user_service/config.py`, `.env.local`/`.env` existentes | Desarrollo por defecto | `users_bank` / 8000 | PostgreSQL, Redis; Account para aprovisionar | `(cd user_service && .venv/bin/python -B -m uvicorn main:app --host 127.0.0.1 --port 8000)` | Arrancado; `/docs` 200 |
| Relay User | El mismo `config.py` | Desarrollo por defecto | `users_bank` / sin HTTP | PostgreSQL, Kafka | `(cd user_service && .venv/bin/python -B -m notifications.relay)` | Proceso independiente activo |
| Account | `account/src/main/resources/application.yaml` y `application-dev.yml` | `dev` | `account_service` / 8082 | PostgreSQL, Kafka; JWT emitido por User para acciones personales | `(cd account && ./mvnw spring-boot:run)` | Arrancado; OpenAPI 200; Flyway/Hibernate correctos |
| Transaction | `Transaction/src/main/resources/application.yaml` y `application-dev.yml` | `dev` | `transaction` / 8083 | PostgreSQL; Account para ejecutar/enriquecer transferencias | `(cd Transaction && ./mvnw spring-boot:run)` | Arrancado; OpenAPI 200; Flyway/Hibernate correctos |
| Notification | `notification/src/main/resources/application.yaml` y `application-dev.yml` | `dev` | `notification_service` / 8086 | PostgreSQL, Kafka, User canónico; Resend para entregar | `(cd notification && ./mvnw spring-boot:run)` | Arrancado; documento interno 200 con credencial; propiedades Resend resueltas |
| Gateway | `gateway/src/main/resources/application.yaml` y `application-dev.yml` | `dev` | Sin base / 8080 | User, Account y Transaction para enrutar | `(cd gateway && ./mvnw spring-boot:run)` | Arrancado; `/docs` y los tres documentos 200 |

El IDE puede ejecutar directamente la clase `main` de cada servicio Spring con ese working directory y sin perfiles activos. Para Python se usa el intérprete `.venv/bin/python` de User, el módulo `uvicorn`, y los mismos argumentos de la tabla. El relay se ejecuta como módulo Python independiente, desde `user_service/`.

Para la comprobación Maven se usaron además `-o` (caché ya disponible) y `-Dspring-boot.run.addResources=true` (recursos fuente disponibles ante recompilaciones del IDE); ninguna opción introduce valores de aplicación. El helper anterior continúa siendo opcional: **no fue la evidencia de este arranque**.

Arrancar un proceso no completa una operación distribuida: una transferencia exige Gateway → Transaction → Account, saldos y destinatario válidos; entregar un código exige API User, su relay, Kafka, Notification y Resend. Ninguna de esas operaciones se ejecutó en esta verificación.

## Defaults y sobrescritura

PostgreSQL: `localhost:5432`, usuario de desarrollo acordado y contraseña académica proporcionada; bases propias de la tabla. Se completaron esos valores efectivos, sin repetir la contraseña en este informe. Redis: `localhost:6379`. Kafka para procesos host: `localhost:9092`.

Se conservaron los nombres de variables existentes y los del runner: `DB_ACCOUNT_*`, `TRANSACTION_DB_*`, `DB_NOTIFICATION_*`, `SPRING_DATASOURCE_*`, `ACCOUNT_JWT_*`, `TRANSACTION_JWT_*`, `GATEWAY_SECURITY_*`, `LOCAL_PUBLIC_KEY`, `ISSUER`, `AUDIENCE` y las variables de URL/puerto. Las precedencias de aliases existentes se expresan con placeholders anidados; los nombres específicos de cada servicio tienen prioridad.

Ejemplo efectivo en Transaction:

```yaml
server:
  port: ${TRANSACTION_PORT:8083}
```

Sobrescritura real comprobada:

```bash
(cd Transaction && TRANSACTION_PORT=8183 ./mvnw spring-boot:run)
```

Respondió HTTP 200 en `8183` con solo esa variable. Se detuvo exclusivamente ese proceso de comprobación y se arrancó de nuevo sin ella: quedó en `8083`. Las variables externas siguen teniendo prioridad sobre los defaults.

En Python se centralizó la carga en `config.py`: **entorno explícito → `.env.local` si existe, si no `.env` → defaults de desarrollo**. Se conserva `load_dotenv(..., override=False)`, con rutas relativas al archivo del módulo, no al CWD accidental. API, conexión DB, JWT, Redis, aprovisionamiento, resolución canónica y relay reutilizan esa configuración. Las lecturas siguen siendo dinámicas para respetar las sobrescrituras de pruebas. Con `APP_ENV=production` no se aplican los defaults académicos. No se cambió la condición de seguridad que permite exponer códigos únicamente cuando se autoriza explícitamente en desarrollo.

## JWT, credenciales y Resend

Los defaults mantienen exactamente issuer/audience del emisor actual y las credenciales internas existentes. Account y User comparten una; Notification y User comparten otra distinta. No se regeneró el par RSA ni se distribuyó la clave privada. Los perfiles Java resuelven la clave pública como `file:../user_service/keys/public.pem` desde cada módulo, sobrescribible mediante las variables existentes. Python conserva sus rutas de claves basadas en el directorio del proyecto.

La configuración efectiva `dev` de Notification contiene la clave de pruebas proporcionada, el remitente acordado y el destinatario técnico existente, con override por variable. Es configuración académica versionada bajo la autorización expresa del pedido; este informe y los logs de arranque no reproducen los valores de las claves. El endpoint predeterminado es Resend real, sin override simulado. El destinatario técnico actual es `delivered@resend.dev`, **no un buzón personal**; esa propiedad no redirige los correos de los usuarios del flujo normal.

No se contactó al proveedor para enviar. Su aceptación y recepción final siguen sin verificarse. El modo técnico anterior continúa siendo opt-in; no se ejecutó durante este trabajo.

## Otros perfiles y aislamiento

- **test:** seleccionado explícitamente por Surefire/Failsafe y por las configuraciones de integración que también se ejecutan desde IDE. Testcontainers mantiene bases/puertos dinámicos. Notification dispone de `src/test/resources/application-test.yml` con credencial sintética y endpoint HTTP local, sustituido por el servidor simulado donde corresponde. La prueba MVC que necesita el perfil dev tiene overrides sintéticos explícitos y servicio mockeado. La prueba de configuración dev solo carga propiedades: no crea clientes, dispatcher o conexiones.
- **docker de Account/Notification:** PostgreSQL usa el nombre real `postgres_db`; Kafka, `kafka:29092`. Se deben proporcionar credenciales, puertos y, cuando aplica, clave montada/issuer/audience mediante las variables existentes. Notification exige `USER_SERVICE_URL` con una dirección resoluble de User dentro de esa red; no se inventa un contenedor User ni se usa localhost como otro contenedor. Estos perfiles necesitan conectividad de red compartida y no se arrancaron aquí. No se creó una contenerización nueva ni perfiles Docker innecesarios para otros módulos.
- **Otros perfiles Spring explícitos:** no heredan automáticamente dev; requieren la configuración externa que corresponda. No se añadieron perfiles vacíos ni se cambiaron sus propósitos.

## Evidencia local y pruebas

Las cuatro bases ya existían. Se comprobó conexión real con los datos acordados y permiso `CONNECT`; no hubo base/usuario inexistente, contraseña incorrecta ni permisos insuficientes. Las revisiones se conservaron: User `f124ab809e31`, Account Flyway `6`, Transaction `2`, Notification `3`. No se borraron bases, tablas o volúmenes ni se modificaron contenedores.

Los procesos directos se lanzaron con un entorno de sistema reducido (PATH/JDK, HOME y variables básicas del SO), **sin DB/JWT/Resend/perfil/URLs de aplicación**. Los logs Spring confirmaron «No active profile set … default … dev». Notification confirmó la resolución efectiva de propiedades y el endpoint real sin imprimir credenciales. Se comprobaron las conexiones reales y las rutas públicas, no un runner con bases temporales.

Gateway: **http://localhost:8080/docs**. `/openapi/user`, `/openapi/account` y `/openapi/transaction` respondieron 200 con servidores relativos `/api/user`, `/api/account`, `/api/transaction`. Se mantienen Bearer y el bloqueo de rutas internas; no se duplicaron prefijos ni aparecieron servidores internos en los documentos.

Resultados:

- Python: tres pruebas sin HTTP/DB de defaults, prioridad dotenv/entorno y ausencia de defaults dev en producción, aprobadas.
- Account: `clean verify`, 184 pruebas Surefire y 91 Failsafe aprobadas.
- Gateway: `clean verify`, 17 aprobadas.
- Notification: `clean verify`, 74 unitarias y 14 integraciones aprobadas; una prueba real opt-in omitida.
- Transaction: 16 unitarias y 24 integraciones aprobadas al repetir `verify`. El primer intento paralelo tuvo un timeout en el caso HTTP existente de 150 ms; no se cambiaron límites, pruebas ni código financiero para ocultarlo.

Estos tests no enviaron correos reales. Las integraciones usaron su infraestructura aislada como regresión; **la evidencia del arranque dev es la instalación local descrita arriba**. Los procesos quedaron activos en los puertos habituales y el relay siguió independiente. Logs/PIDs locales permanecen bajo `.local/run/`, excluido de Git.

El commit de configuración/documentación puede localizarse con `git log --oneline -- docs/reports/development-defaults.md`. Se revisó staged, se conservaron exclusiones de fotos/videos/claves privadas y cambios previos, y no se hizo push. No se añadieron funcionalidades ni refactorizaciones ajenas a la configuración.
