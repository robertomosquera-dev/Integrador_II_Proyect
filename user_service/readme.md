# User Service

Configuración efectiva actual: `config.py` centraliza defaults y dotenv para API/relay. Consulte [development-defaults.md](../docs/reports/development-defaults.md) para arranque directo, prioridad de variables y resultados locales.

Servicio de usuarios, administradores y autenticación desarrollado con FastAPI y PostgreSQL. Usa JWT firmados con RSA para autenticación y permisos asociados a cada cuenta.

## Preparación

Desde `user_service/`, instala `requirements.txt` en el entorno virtual y configura `.env` o `.env.local` con `DB_USER`, `DB_PASSWORD`, `DB_HOST`, `DB_PORT`, `DB_NAME`, `ISSUER`, `AUDIENCE` y `ACCESS_TOKEN_MINUTES`. El servicio carga las claves existentes de `keys/private.pem` y `keys/public.pem`.

Para iniciar la API:

```bash
.venv/bin/python -m uvicorn main:app --reload
```

Swagger está en `/docs`. Las migraciones de la base de desarrollo se aplican con `.venv/bin/python -m alembic upgrade head`; `Base.metadata.create_all()` se usa en las pruebas y no actualiza tablas ya existentes.

## Contratos de autenticación

### Registro de usuario: `POST /auth/register/user`

Es público y recibe `multipart/form-data` con tres campos obligatorios:

| Campo | Tipo | Contenido |
| --- | --- | --- |
| `request` | texto | JSON válido para `UserRequest` |
| `face` | archivo | Fotografía del rostro, por ejemplo JPEG o PNG |
| `face_video` | archivo | Video reservado para la futura prueba de vida |

`UserRequest` requiere `names`, `surnames`, `email`, `phone`, `mac_address`, `document` y `password`. `document_type` es opcional y toma `dni` por defecto. El servidor devuelve `201` con `UserResponse`: `id`, datos de la cuenta, `status`, `created_at` y `updated_at`. La respuesta no incluye contraseña ni embedding.

Ejemplo:

```bash
curl -X POST http://localhost:8000/auth/register/user \
  -F 'request={"names":"Ana","surnames":"Pérez","email":"ana@example.com","phone":"999999999","mac_address":"dispositivo-1","document_type":"dni","document":"12345678","password":"ClaveSegura123"}' \
  -F 'face=@ruta/a/foto.jpg' \
  -F 'face_video=@ruta/a/video.mp4'
```

El registro decodifica la foto con OpenCV, reduce su lado mayor a 640 píxeles cuando hace falta y exige exactamente un rostro detectado por YuNet. SFace alinea el rostro y produce un embedding de 128 valores que se almacena con el usuario. Al crear la cuenta se asignan automáticamente todos los permisos cuyo destino es `USER`.

Los modelos YuNet y SFace se cargan desde `user_service/biometrics/models/` al iniciar el servicio.

**La prueba de vida del video todavía no está implementada.** `face_video` es obligatorio en el contrato HTTP, pero actualmente no se analiza. El flujo actual no acredita que la persona esté presente; no debe usarse como registro biométrico validado hasta completar esa comprobación. Los errores de decodificación o detección se lanzan como `ValueError` y actualmente el middleware los presenta como error HTTP 500 genérico.

### Registro de admin: `POST /auth/register/admin`

Requiere un token de un admin con el permiso `admins.create`. Recibe un JSON `AdminRequest` con `names`, `surnames`, `email`, `password` y, opcionalmente, `status` y `permissions` (lista de nombres). A diferencia del usuario, los permisos del admin se asignan manualmente durante el registro. Devuelve `201` con `AdminResponse`.

### Inicio de sesión y claves públicas

Los logins por credenciales son públicos y tienen contratos separados. `POST /auth/login/credentials/user` recibe `email`, `password` y `mac_id` en JSON; `mac_id` debe coincidir con el `mac_address` del registro. `POST /auth/login/credentials/admin` recibe solo `email` y `password`. Ambos devuelven `access_token` y `token_type: bearer`. El JWT incluye el identificador, tipo de principal y nombres de sus permisos. Los endpoints protegidos usan `Authorization: Bearer <token>` y verifican tipo de principal y permiso.

`GET /.well-known/jwks.json` es público y expone **solo la clave pública** RSA en JWKS (`kty`, `kid`, `use`, `alg`, `n`, `e`) para que otros servicios validen los JWT.

### Rutas protegidas relacionadas

| Ruta | Acceso | Función |
| --- | --- | --- |
| `GET /users/me` | `user` + `users.read` | Consulta la cuenta identificada por el token |
| `PATCH /users/update` | `user` + `users.update` | Actualiza los datos propios con `UserUpdate` |
| `PATCH /users/change-status` | `user` + `users.status.update` | Cambia el estado propio; `new_status` es parámetro de consulta |
| `GET /admins/{admin_id}` | `admin` + `admins.read` | Consulta un administrador |
| `PATCH /admins/update/{admin_id}` | `admin` + `admins.update` | Actualiza un administrador con `AdminUpdate` |
| `PATCH /admins/users/{user_id}/change-status` | `admin` + `users.status.manage` | Cambia el estado de un usuario; `new_status` es parámetro de consulta |

Los permisos se consultan con `GET /permission?name=...` o `GET /permission/?permission=...`, ambos para admins con `permissions.read`.

### Permisos que deben existir en la base

| Rol | Permisos usados por las rutas |
| --- | --- |
| `USER` | `users.read`, `users.update`, `users.status.update` |
| `ADMIN` | `admins.create`, `admins.read`, `admins.update`, `users.status.manage`, `permissions.read` |

Estos nombres se usan en las dependencias de autorización; crea los permisos de cada destino en PostgreSQL antes de asignarlos. El registro y el login de usuario son públicos.

## Pruebas de integración biométrica

Coloca una fotografía de prueba con **un solo rostro visible** en `user_service/test/face.jpg`. Ese nombre exacto lo usa la fixture de `test/conftest.py`; la foto se envía al endpoint sin redimensionarla en el test. El servicio se encarga del redimensionado. `user_service/.gitignore` excluye la foto del control de versiones.

Ejecuta desde `user_service/`:

```bash
.venv/bin/python -m pytest -q test/test_register_user_integration.py test/test_auth_service.py
```

La fixture de `conftest.py` crea la base PostgreSQL `user_service_test` si no existe y crea sus tablas a partir de los modelos. La cuenta configurada debe poder crear bases de datos. Cada prueba revierte su sesión al terminar. La prueba con la foto real recorre HTTP, YuNet, SFace, servicio y persistencia; otras pruebas cubren permisos automáticos, imagen inválida, ausencia de rostro y varios rostros. La prueba de vida no está cubierta porque aún no existe.
