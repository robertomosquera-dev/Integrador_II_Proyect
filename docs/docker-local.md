# Arrancar LlamaBank con Docker

En una máquina con Docker Engine o Docker Desktop y una versión de Compose que admita `--wait`, ejecuta estos comandos. La primera construcción descarga imágenes, dependencias Maven y paquetes Python. Reserva varios GB de disco y memoria para PostgreSQL, Kafka, los servicios Java y los modelos biométricos. Consulta la plataforma probada en el [informe de verificación](reports/docker-local-platform.md).

```sh
git clone https://github.com/robertomosquera-dev/Integrador_II_Proyect.git
cd Integrador_II_Proyect
docker compose up -d --build
docker compose ps -a
```

Abre [el panel administrativo](http://localhost:8080/admin/), [Swagger de la plataforma](http://localhost:8080/docs) o [Kafka UI](http://localhost:7070). Gateway sirve las APIs y dirige el navegador al frontend del mismo origen. Docker incluye los runtimes Java y Python y ejecuta las migraciones. Los modelos y las claves académicas proceden del clon.

Un único PostgreSQL contiene `users_bank`, `account_service`, `transaction` y `notification_service`. Es normal que `db-init`, `user-migrate` y `kafka-topics` terminen con código 0. User y el relay utilizan la misma imagen. Para localizar un fallo de arranque o seguir un proceso concreto usa, por ejemplo,

```sh
docker compose logs db-init user-migrate kafka-topics
docker compose logs --tail=60 account transaction gateway
docker compose logs -f user-relay notification
```

## Entrar al panel por primera vez

Utiliza un administrador activo. Si la base es nueva, ejecuta este comando desde la raíz. Los permisos ya están inicializados y la contraseña se solicita en la terminal.

```sh
docker compose exec user-service python -c '
from getpass import getpass
from database import SessionLocal
from admins.repository import AdminRepository
from admins.service import AdminService
from admins.schemas import AdminRequest
from permissions.repository import PermissionRepository
from permissions.service import PermissionService

admin = AdminRequest(
    names=input("Nombres "),
    surnames=input("Apellidos "),
    email=input("Correo "),
    password=getpass("Contraseña "),
    permissions=["admins.read", "users.status.manage"],
)
with SessionLocal.begin() as session:
    service = AdminService(AdminRepository(session), PermissionService(PermissionRepository(session)))
    service.save_admin(admin)
print("Administrador creado.")
'
```

Entra en el panel con ese correo y contraseña. La lista estará vacía hasta registrar usuarios. Para probar el flujo manual abre Swagger, elige User Service y registra un usuario con material biométrico autorizado y un buzón propio. En la verificación envía el código recibido, el `registration_token` de la respuesta de registro y el mismo dispositivo como `mac_id`. La activación devuelve el JWT de usuario para llamar a las APIs directamente. El panel permite seleccionar su producto para el abono de desarrollo. Con un segundo destino válido, crea la transferencia mediante Transaction y consulta saldo y movimientos en Account. Notification utiliza Resend real en este arranque.

## Parar y actualizar

```sh
docker compose down
docker compose up -d
# Después de modificar fuentes o Dockerfiles
docker compose up -d --build
```

Usa la misma carpeta y nombre de proyecto para reutilizar sus volúmenes. `down` conserva PostgreSQL, Kafka y Redis. En la instalación anterior, `Services/docker-compose.yml` sirve para el modo en el que los procesos corren en el host. Si ocupa 7070, detén ese conjunto con `docker compose -f Services/docker-compose.yml stop` antes de iniciar el nuevo. El PostgreSQL externo `postgres_db` tiene su propio volumen y puede seguir sirviendo a sus otros clientes. Un proyecto Compose nuevo empieza con sus propias bases. Los datos históricos del contenedor externo permanecen allí.

La prueba automática de mantenimiento usa el modo `./scripts/account-e2e.sh compose` del runner en Linux, con los recursos autorizados, JDK, entorno Python y Firefox del runner. Arranca otro proyecto con puertos dinámicos y proveedor de correo simulado. Para ejecutar o utilizar la plataforma basta el primer bloque de esta guía.
