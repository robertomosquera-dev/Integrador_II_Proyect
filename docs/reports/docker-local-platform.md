# Verificación de la plataforma local en Docker

Se añadió `compose.yaml` como entrada oficial. Desde la raíz de un clon, el comando de uso es `docker compose up -d --build`. Los comandos de uso, administración y reconstrucción están en la [guía Docker local](../docker-local.md).

## Imágenes y datos

| Servicio construido | Base de imagen | Verificación |
|---|---|---|
| User API, migrador y relay | Python 3.14 sobre Debian Bookworm | Reutilizan una imagen. La construcción importa FastAPI y carga el modelo anti-spoof con ONNX en CPU. |
| Account y Notification | Amazon Corretto 21 Alpine | Compilan con Maven Wrapper dentro de Docker y arrancan desde el JAR. |
| Transaction y Gateway | Amazon Corretto 25 Alpine | Compilan con Maven Wrapper dentro de Docker y arrancan desde el JAR. |
| Frontend | Nginx Alpine | Copia los recursos administrativos de Gateway y los sirve bajo `/admin/`. |

PostgreSQL 16, Redis 7, Kafka KRaft 3.7.0 y Kafka UI reutilizan sus imágenes. Se publican Gateway en `127.0.0.1:8080` y Kafka UI en `127.0.0.1:7070`. Los demás servicios se comunican mediante DNS de Docker. Las claves de desarrollo se montan en modo lectura. La privada se monta en User API y las públicas en los validadores Java. Las imágenes excluyen los archivos biométricos personales, las claves, el entorno virtual del host y los dotenv de User.

El volumen de PostgreSQL contiene `users_bank`, `account_service`, `transaction` y `notification_service`. El proyecto Compose tiene volúmenes propios para PostgreSQL, Redis y Kafka. La infraestructura anterior de `Services/` quedó detenida para liberar Kafka UI y evitar duplicar Redis y Kafka. Sus volúmenes se conservan. El PostgreSQL `postgres_db` pertenece a otro proyecto y sigue disponible para el modo en el host. Sus bases históricas permanecen en ese volumen.

## Comprobaciones

- `docker compose config` se validó en el repositorio y en un clon sin archivos locales. La entrada para desarrollo en el host también valida y reutiliza las definiciones de infraestructura.
- La construcción desde el clon produjo las seis imágenes anteriores, con caché Docker de dependencias. En la primera construcción se descargaron dependencias Maven y los paquetes Python. Se comprobó mediante un contenedor que User carga OpenCV, ONNX y Redis.
- En un clon y proyecto sin volúmenes previos se ejecutó `docker compose up -d --build` con los puertos predeterminados. Los diez servicios de larga duración pasaron sus controles de salud y las tres tareas de inicialización terminaron con código 0. `/docs`, `/admin/` y el módulo JavaScript del panel devolvieron `200`. Los documentos OpenAPI devolvieron `/api/user`, `/api/account` y `/api/transaction` como servidores externos, y el broker expuso los cuatro topics previstos.
- La suite de Gateway, ejecutada con `./mvnw test` y JDK 25, aprobó 19 pruebas.
- En el recorrido aislado, Firefox autenticó al administrador y abrió los productos del usuario registrado. El registro usó archivos autorizados que permanecen fuera de las imágenes. El simulador recibió los dos códigos persistidos, dos bienvenidas y la confirmación de transferencia. Los saldos fueron 750 y 250 PEN, con débito y crédito asociados a una sola operación. La repetición idéntica devolvió el mismo resultado y la repetición con otro importe respondió `409`. Transaction devolvió un destinatario reciente verificado.

| Base | Migración consultada por SQL |
|---|---|
| `users_bank` | Alembic `f124ab809e31` |
| `account_service` | Flyway `6` |
| `transaction` | Flyway `2` |
| `notification_service` | Flyway `3` |

El modo de prueba usa las imágenes de Compose y el mismo runner del repositorio:

```sh
ACCOUNT_E2E_FACE="/ruta/a/la/foto-autorizada.jpeg" \
ACCOUNT_E2E_LIVE_VIDEO="/ruta/al/video-autorizado.mp4" \
./scripts/account-e2e.sh compose
```

Para esa prueba se usaron JDK 25, el entorno Python local del runner, Firefox y geckodriver. Compose asignó puertos de prueba dinámicos y el runner sustituyó la URL de Resend antes de arrancar Notification. Se usaron bases y colas reales con correo simulado. El arranque manual configura Resend real. La verificación automática no envió correos reales. Maven registró una prueba aprobada, sin fallos ni omisiones, en 291 segundos de ejecución del escenario.

Después de `docker compose down` y `up -d`, PostgreSQL conservó los dos usuarios, siete permisos, una solicitud de transferencia y cinco entregas en estado `SENT`. `kafka-get-offsets.sh` devolvió offsets finales 0 y 1 en las dos particiones de `transfer.events`, lo que confirma que se conservó el evento de la prueba. `db-init`, Alembic y la inicialización de topics volvieron a terminar correctamente. El runner comprobó de nuevo OpenAPI y los saldos de 750 y 250 PEN por Gateway.

## Incidencias corregidas

- Un volumen Kafka nuevo era de solo lectura para el usuario del proceso en el directorio anterior. El volumen se monta ahora en el directorio de datos que la imagen prepara para el broker.
- La distribución Python `booktype`, sin consumidores en el código, sobrescribía `redis/exceptions.py` al reinstalar dependencias. Se retiró de `requirements.txt` y la construcción valida el import de la aplicación.
- Tomcat devuelve un `401` sin frase de estado para documentación interna de Notification. El healthcheck comprueba el código y conserva la protección de la ruta.

Se probó en Linux amd64 con Docker Engine 29.10 y Compose 5.8. El funcionamiento de los paquetes biométricos en ARM y otras arquitecturas queda sin comprobar. El recorrido verificó la entrega de Notification hasta el simulador de Resend. El envío a un buzón real queda como prueba manual.

Cambios principales en `43ecad0` (especificación), `a4453ff` (imágenes y Compose), `dc31ec5` (runner), `0ef73b0` (reutilización de infraestructura), `c8e664e` (Kafka), `90c6e7a` (User), `7bef53e` (limpieza de pruebas) y `36632dd` (salud de Notification). La guía y este informe se incluyen en el commit documental de cierre.
