# User Service

[Arrancar toda la plataforma con Docker Compose](docs/docker-local.md)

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
| `face_video` | archivo | Video MP4 para la prueba de vida, con los límites del contrato OpenAPI |

`UserRequest` requiere `names`, `surnames`, `email`, `phone`, `mac_address`, `document` y `password`. `document_type` es opcional y toma `dni` por defecto. El servidor devuelve `201` con el `id`, estado `inactive`, datos públicos, `accountProvisioningStatus`, `registration_token` y `registration_expires_at`. Guarda el token temporal para completar el alta. Caduca a los 30 minutos y carece de acceso bancario.

Ejemplo:

```bash
curl -X POST http://localhost:8000/auth/register/user \
  -F 'request={"names":"Ana","surnames":"Pérez","email":"ana@example.com","phone":"999999999","mac_address":"dispositivo-1","document_type":"dni","document":"12345678","password":"ClaveSegura123"}' \
  -F 'face=@ruta/a/foto.jpg' \
  -F 'face_video=@ruta/a/video.mp4'
```

El registro decodifica la foto con OpenCV, reduce su lado mayor a 640 píxeles cuando hace falta y exige exactamente un rostro detectado por YuNet. SFace alinea el rostro y produce un embedding de 128 valores que se almacena con el usuario. Al crear la cuenta se asignan automáticamente todos los permisos cuyo destino es `USER`.

Los modelos YuNet y SFace se cargan desde `user_service/biometrics/models/` al iniciar el servicio.

User Service ejecuta la prueba de vida del video antes de procesar la fotografía y crear la cuenta.

### Activación e inicio de sesión

Llama a `PATCH /api/user/auth/users/{userId}/verify` a través de Gateway con el código que llegó al correo, el token temporal de la respuesta de registro y el mismo identificador de dispositivo enviado en `mac_address`.

```json
{
  "code": "12345",
  "registration_token": "<token temporal devuelto al registrar>",
  "mac_id": "dispositivo-1"
}
```

El `200` devuelve `access_token`, `token_type` y el estado de aprovisionamiento vigente (`READY` o `PENDING`). Usa ese JWT directamente en `Authorization: Bearer …`. Completar el alta ya no requiere llamar al endpoint de login ni volver a introducir credenciales. El contexto y el código se consumen al activar. Si se pierde el contexto o la respuesta con la sesión, el flujo de recuperación sigue utilizando la activación legada con `?code=...` y el login existente.

### Registro de admin: `POST /auth/register/admin`

Requiere un token de un admin con el permiso `admins.create`. Recibe un JSON `AdminRequest` con `names`, `surnames`, `email`, `password` y, opcionalmente, `status` y `permissions` (lista de nombres). A diferencia del usuario, los permisos del admin se asignan manualmente durante el registro. Devuelve `201` con `AdminResponse`.

### Inicio de sesión y claves públicas

Los logins por credenciales son públicos y tienen contratos separados. `POST /auth/login/credentials/user` recibe `document`, `password` y `mac_id` en JSON. Para abrir sesión, `mac_id` debe coincidir con el dispositivo asociado. `POST /auth/login/credentials/admin` recibe solo `email` y `password`. Los inicios de sesión correctos devuelven `access_token` y `token_type: bearer`. El JWT incluye el identificador, tipo de principal y nombres de sus permisos. Los endpoints protegidos usan `Authorization: Bearer <token>` y verifican tipo de principal y permiso.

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

## Pruebas de integración biométrica

Coloca una fotografía de prueba con **un solo rostro visible** en `user_service/test/face.jpg`. Ese nombre exacto lo usa la fixture de `test/conftest.py`; la foto se envía al endpoint sin redimensionarla en el test. El servicio se encarga del redimensionado. `user_service/.gitignore` excluye la foto del control de versiones.

Ejecuta desde `user_service/`:

```bash
.venv/bin/python -B -m pytest -q test/test_registration_session.py test/test_user_activation.py
```

Prepara una base PostgreSQL aislada `user_service_test` con Alembic y los permisos base. Las pruebas locales revierten su sesión al terminar y usan la foto y el video de prueba autorizados. Las rutas de los archivos se pueden indicar con `ACCOUNT_E2E_FACE` y `ACCOUNT_E2E_LIVE_VIDEO`. El runner `./scripts/account-e2e.sh compose` comprueba el recorrido por Gateway y Account con Resend simulado.
