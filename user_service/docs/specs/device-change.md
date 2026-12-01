# Cambio de dispositivo

Login existente: POST /auth/login/credentials/user, JSON document/password/mac_id.
Primero contraseña y estado activo; mismo dispositivo conserva 200 con JWT.
Otro dispositivo responde 202 {status: "device_change_required",
temporary_credential, expires_at}, sin JWT ni sesión. Credencial aleatoria de
256 bits, solo se guarda SHA-256. No es un JWT. El login facial conserva PAD e
identificación; no puede identificar una cuenta desde un dispositivo desconocido.
El cambio se inicia con credenciales y después requiere volver a iniciar sesión.

POST /auth/device-change/request: {temporary_credential}. Respuesta 200
{status: "awaiting_verification"}, sin código normalmente. Genera código seguro
de seis cifras y guarda Argon2 mediante la utilidad existente. El método de
generación devuelve el código para futura mensajería; no se envía ni se registra.
POST /auth/device-change/confirm: {temporary_credential, code}. Respuesta 200
{status: "completed", login_required: true}, sin JWT.

Solicitud válida 10 minutos; código 5 minutos, sin superar la solicitud.
Estados: pending -> awaiting_verification -> completed; pending/awaiting pueden
terminar expired o cancelled (cuenta/dispositivo desactualizados). Cinco códigos
incorrectos llevan a locked. No regenerar código ni reiniciar intentos en la
misma solicitud. Estado terminal elimina ambos verificadores. Código equivocado:
400; credencial inválida/reutilizada: 401; estado incorrecto/desactualizado o nuevo
dispositivo ocupado: 409; vencimiento: 410; quinto fallo: 429. Errores usan
{code,isError,message}; validación de esquema conserva 422 de FastAPI.

SELECT FOR UPDATE de solicitud y cuenta, comprobación de dispositivo anterior y
flush dentro de la transacción existente. Respuestas de error esperadas retornan
normalmente para confirmar intentos/estado. Savepoint protege conflicto de MAC
único. No cambiar biometría, ni MAC mientras esté pendiente. Dos solicitudes
concurrentes no pueden reemplazar un cambio ya confirmado.

Reutilizar revocación Redis existente para sesiones conocidas del usuario al
confirmar. Redis y SQL no son una transacción distribuida: si Redis falla, falla
la petición y SQL se revierte, aunque alguna sesión podría quedar revocada.
JWT no registrados en Redis y validadores externos que solo comprueben firma
siguen válidos hasta expirar; esta tarea no cambia esa política. Una sesión que
se cree concurrentemente con el barrido podría escapar a la revocación.

Configuración existente por variables de entorno/.env.local: APP_ENV=development
y DEVICE_CHANGE_EXPOSE_CODE=true habilitan development_code solo en /request.
Por defecto no se devuelve. Flag activado fuera de development produce 503 antes
de generar código. No habilitar esta combinación en despliegues públicos.

Esquema nuevo: auth.models.DeviceChangeRequest, tabla device_change_requests
(FK users.id, MAC anterior/nuevo, estado string, expiraciones, verificadores,
intentos). Aplicar el esquema localmente antes de usar otro dispositivo. No se
crea al arrancar ni se ejecuta Alembic. Las pruebas crean únicamente esta tabla
dentro de la transacción de db_session en user_service_test y la revierten.

TDD: verificador seguro; login correcto/incorrecto y dispositivo; generación;
fallos/expiración/límite; éxito/reutilización/desactualización; credencial temporal
sin acceso general; modo local explícito; HTTP y persistencia de intentos al
terminar normalmente la dependencia. Sin esperas reales ni datos de desarrollo.

Aplicación manual del esquema (ejecutar por el equipo, no ejecutado en desarrollo
por el agente; usa la BD configurada en .env.local):

```python
from database import engine
from users.models import UserEntity
from auth.models import DeviceChangeRequest
DeviceChangeRequest.__table__.create(engine, checkfirst=True)
```

Prueba manual después de preparar el esquema y con una cuenta activa:

```sh
APP_ENV=development DEVICE_CHANGE_EXPOSE_CODE=true .venv/bin/python -m uvicorn main:app --reload
```

En otra terminal (sustituir document y password por los de la cuenta):

```sh
curl -s http://localhost:8000/auth/login/credentials/user -H 'Content-Type: application/json' -d '{"document":"12345678","password":"CLAVE","mac_id":"android-nuevo"}'
# Copiar temporary_credential de la respuesta 202 a CREDENCIAL.
curl -s http://localhost:8000/auth/device-change/request -H 'Content-Type: application/json' -d '{"temporary_credential":"CREDENCIAL"}'
# Copiar development_code a CODIGO.
curl -s http://localhost:8000/auth/device-change/confirm -H 'Content-Type: application/json' -d '{"temporary_credential":"CREDENCIAL","code":"CODIGO"}'
# Repetir el primer curl: ahora devuelve 200 con JWT.
```

Validación ejecutada: 81 pruebas aprobadas (24 del flujo nuevo, 56 de biometría
/registro y una regresión de login actualizada). Se observó rojo por módulo
inexistente y luego rojo HTTP al interpretar la nueva respuesta como JWT, antes
de sus implementaciones. Se verificaron intentos con savepoint por petición,
rollback si falla Redis, bloqueo SQL FOR UPDATE y rechazo de solicitud obsoleta.
No se hizo una prueba de carga con conexiones concurrentes adicionales. No se
aplicó esquema de desarrollo ni se probaron estos endpoints contra esa base.
El router auth ya está registrado en main.py; no necesita otro registro.
