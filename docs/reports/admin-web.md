# Panel administrativo web

URL: **http://localhost:8080/admin/**. Estado de cierre: **COMPLETO**, comprobado el 4 de diciembre de 2026. Contratos y criterios definidos antes de implementar: [admin-web.md](../specs/admin-web.md).

## Implementación y contratos

Frontend estático servido por Gateway, HTML/CSS/JavaScript con módulos ES, sin framework, bundler, CDN ni dependencias de navegador. Se separan configuración pública, cliente HTTP, APIs, sesión, vistas de login/listado/detalle/cuentas y utilidades DOM/validación. Los textos de API se renderizan con nodos/textContent; no se interpolan como HTML. Formularios etiquetados, feedback accesible, foco y estilos responsive.

| Operación | Ruta por Gateway | Permiso además de principal_type=admin |
|---|---|---|
| Login real | POST `/api/user/auth/login/credentials/admin`, `{email,password}` | Público; validación del administrador activo y contraseña en User |
| Listar/buscar | GET `/api/user/admins/users?page=0&size=20&q=...` | `admins.read` |
| Detalle | GET `/api/user/admins/users/{userId}` | `admins.read` |
| Editar names/surnames/phone | PATCH `/api/user/admins/users/{userId}` | `users.status.manage` |
| Cambiar estado | PATCH `/api/user/admins/users/{userId}/change-status?new_status=...` | `users.status.manage` |
| Cuenta y productos | GET `/api/account/admin/users/{userId}/account` | `admins.read` |
| Abono de pruebas | POST `/api/account/admin/products/{productId}/credit`, `{amount}` | `users.status.manage` y sandbox habilitado |
| Movimientos disponibles | GET `/api/account/admin/transactions?page=0&size=10` | `admins.read` |

El listado, detalle y edición administrativos de User son las tres operaciones mínimas que faltaban. Reutilizan UserService/UserRepository/UserUpdate/UserResponse. Paginación, filtros y orden estable se aplican en PostgreSQL; size máximo 100. Búsqueda por nombre completo, documento/correo, con comodines literales escapados. No se descarga todo para paginar.

El estado de User llega en minúsculas; las acciones se derivan de las transiciones existentes, y el servidor vuelve a validarlas. La interfaz confirma titular y transición, sin pedir un motivo que ese contrato no exige. Campos protegidos extra se rechazan con 422. No se habilitan correo, documento, contraseña o dispositivo para edición, ni eliminación.

Account conserva sus DTO/servicios financieros. Sus movimientos administrativos actuales son globales, sin filtro por producto ni identificador de producto en la respuesta: se rotulan expresamente como **globales**, no como historial del usuario seleccionado. Se recargan junto con cuenta/saldo tras un abono o consulta manual; no se inventó una API de historial por producto.

Se corrigió un error HTTP de Account: al estar ausente el endpoint sandbox, la redistribución ERROR terminaba en 403 y ocultaba el 404. Se permite exclusivamente el dispatcher ERROR para renderizar la respuesta original; una petición normal a las APIs sigue exigiendo JWT/permisos. La prueba HTTP real comprueba administrador→404, anónimo→401 y usuario→403. No se cambió el flag, la regla de producto activo, el ledger ni la autorización financiera.

Gateway solo permite GET de los recursos `/admin/**` y la entrada. Las APIs administrativas no se abren; `/docs`, Swagger, rutas y el cliente HTTP/1.1 existente se conservan.

## Sesión y abono

El JWT se guarda solamente en memoria, con comprobación de tipo admin para presentar el panel. El backend conserva toda la autorización. Logout/recarga limpia el estado; no se agregó un endpoint de logout inexistente. 401 limpia la sesión y vuelve al login; 403 muestra falta de permisos sin cerrar una sesión válida. Un 401 tardío de otra sesión no invalida un login posterior. No se almacenan tokens/contraseñas en storage, URLs o logs del frontend.

El producto receptor se selecciona explícitamente; el formulario muestra titular, producto y moneda, valida importe positivo con hasta 15 enteros/4 decimales y confirma antes de enviar. No se convierte el importe a Number: se envía un literal JSON validado y se conservan los literales monetarios recibidos para presentarlos sin redondeo silencioso. El servidor decide saldos y movimientos.

Edición, estado y abono bloquean envíos duplicados mientras están pendientes. Tras fallo de red/timeout/5xx en una escritura se comunica incertidumbre; el cliente no reintenta. El abono queda bloqueado hasta consultar de nuevo el saldo/movimientos. Consultar no demuestra que una solicitud incierta nunca vaya a ejecutarse: el operador debe revisar antes de decidir un nuevo intento; el contrato sandbox no ofrece idempotencia. Una respuesta 404 explica que la operación de desarrollo no está disponible. No se habilita el sandbox en otros perfiles ni se ejecutan transferencias en nombre de usuarios.

## Administrador de desarrollo

No se agregaron registro público ni credenciales codificadas en el frontend. Las pruebas inicializan administradores exclusivos en bases Testcontainers usando el mecanismo existente del runner. Esos administradores desaparecen al finalizar y **no son cuentas de desarrollo local**.

Si ya existe un administrador activo, usar sus credenciales reales. Para preparar uno en la base de desarrollo autorizada, reutilizar AdminService/PermissionService existentes desde consola; los permisos `admins.read` y `users.status.manage` deben existir (la configuración académica ya incluye su script idempotente `Services/development-permissions.sql`). No introducir la contraseña como argumento ni copiarla en documentación.

Desde `user_service/`, este comando solicita los datos en la terminal y guarda mediante los servicios existentes; no se ejecutó contra la base local durante este trabajo:

```bash
.venv/bin/python -B -c '
from getpass import getpass
from pydantic import ValidationError
from sqlalchemy.exc import SQLAlchemyError
from database import SessionLocal
from admins.schemas import AdminRequest
from admins.repository import AdminRepository
from admins.service import AdminService
from permissions.repository import PermissionRepository
from permissions.service import PermissionService
try:
    data = AdminRequest(names=input("Nombres: "), surnames=input("Apellidos: "),
        email=input("Correo: "), password=getpass("Contraseña: "),
        permissions=["admins.read", "users.status.manage"])
    with SessionLocal.begin() as session:
        AdminService(AdminRepository(session), PermissionService(PermissionRepository(session))).save_admin(data)
    print("Administrador creado mediante el servicio existente.")
except (ValidationError, ValueError, SQLAlchemyError) as error:
    print("No se pudo crear el administrador; revisar datos/permisos o correo ya existente. Tipo:", type(error).__name__)
'
```

Después iniciar User, Account y Gateway con su configuración dev y abrir `/admin/`. Se mantienen los comandos individuales documentados en [development-defaults.md](development-defaults.md). El listado requiere User; cuentas/abono requieren Account; el abono necesita `account.sandbox-credit.enabled=true`, producto activo y permiso adecuado. No hace falta Transaction/Notification para estas operaciones administrativas, y no se añadieron operaciones administrativas sobre transferencias.

Con PostgreSQL/Redis/Kafka locales disponibles y JDK 25 seleccionado, ejecutar desde la raíz en tres terminales:

```bash
(cd account && ./mvnw spring-boot:run)
(cd user_service && .venv/bin/python -B -m uvicorn main:app --host 127.0.0.1 --port 8000)
(cd gateway && ./mvnw spring-boot:run)
```

Entrar con el correo/contraseña del administrador activo preparado por el mecanismo anterior. Recargar la página exige iniciar sesión nuevamente. La verificación conjunta usa puertos y bases aisladas y detiene sus propios procesos al terminar; no deja un administrador de pruebas en desarrollo.

## Pruebas y repetición

Se escribieron primero pruebas de los endpoints faltantes y de acceso estático, y pruebas aisladas de sesión/cliente/importes. Las comprobaciones SQL usan PostgreSQL 16 real de la configuración existente. El error 404→403 se reprodujo primero en navegador y después en una integración HTTP antes de corregirlo.

Se amplió **el runner existente** `scripts/account-e2e.sh` / `AccountUserSystem` con el modo `admin`. Reutiliza la configuración PostgreSQL, Redis y Kafka existentes del runner y los métodos de arranque; el helper WebDriver existente de Swagger administra el navegador, sesión y limpieza. No hay otro orquestador ni sistema de integración.

Desde la raíz, con JDK 25 y Node 24 disponibles, comando utilizado en este entorno:

```bash
export JAVA_HOME="$HOME/.sdkman/candidates/java/25.0.4-amzn"
export PATH="$JAVA_HOME/bin:$PATH"
MAVEN_ARGS=-o \
ACCOUNT_E2E_GECKODRIVER=/snap/firefox/current/usr/lib/firefox/geckodriver \
ACCOUNT_E2E_FIREFOX=/snap/firefox/current/usr/lib/firefox/firefox \
./scripts/account-e2e.sh admin
```

No requiere material biométrico: los usuarios son fixtures autorizadas de lectura/administración; el login de administradores es HTTP real. El recorrido usa navegador Firefox real, Gateway/User/Account reales, JWT emitido por el login, PostgreSQL real y abono financiero real. Los requests de cliente pasan por Gateway; solo las fixtures iniciales aprovisionan cuentas por el contrato interno autorizado. No se escribe en bases de desarrollo ni se altera infraestructura ajena.

Casos del recorrido: credenciales incorrectas; usuario normal rechazado; login admin; página de 20 y segunda página; búsqueda global y vacío; detalle; renderizado XSS seguro; edición permitida/doble envío; rechazo backend de campos protegidos; transición de estado; producto explícito; precisión/validación; abono y movimientos; resultado incierto después de ejecución real sin segundo envío automático; consulta del saldo; logout/recarga sin sesión; principal solo lectura/403 conservando sesión; JWT expirado/401; sandbox deshabilitado sin nuevo crédito.

Las confirmaciones nativas se aceptan de forma controlada en el navegador y se comprueba su texto con titular/producto. Para la incertidumbre, el navegador descarta una respuesta **después** de que el endpoint real la genere: no simula dinero ni una respuesta de éxito. El ledger se comprueba desde la fixture: dos intenciones explícitas, dos movimientos y saldo final 13.3456; los dobles clics no agregan movimientos. El escenario deshabilitado conserva ese resultado. Las pruebas unitarias de cliente simulan únicamente fetch y no se cuentan como evidencia del recorrido real.

Verificaciones completas ejecutadas con ese JDK y caché Maven disponible:

```bash
(cd gateway && ./mvnw -o clean verify)
(cd account && ./mvnw -o clean verify)
```

- Gateway: 19 pruebas JVM aprobadas; una ejecuta las seis pruebas Node de sesión, cliente HTTP y precisión monetaria.
- Account: 184 pruebas Surefire y 93 Failsafe aprobadas, incluidas las dos nuevas comprobaciones HTTP del sandbox deshabilitado.
- User: 32 comprobaciones afectadas aprobadas mediante el runner, en PostgreSQL 16 aislado: endpoints administrativos y regresiones de servicios/esquemas de administrador/usuario.
- Recorrido conjunto: `./scripts/account-e2e.sh admin` aprobado, una prueba del sistema y ambos escenarios de Firefox (sandbox habilitado/deshabilitado), finalizado a las 05:29 del 04/12/2026 (America/Lima). Confirmados saldo 13.3456 y dos movimientos, también después del reinicio con abono deshabilitado.
- Se observaron y corrigieron las pruebas rojas de rutas faltantes, acceso a estáticos y HTTP del sandbox. Los intentos intermedios del navegador detectaron además un error de opciones select y problemas del propio harness (importación dinámica, HTTP/2 y espera de carga); se corrigieron antes del recorrido final. No se debilitó ninguna validación del backend.

No se ejecutaron biometría, transferencias ni correos reales: no forman parte del recorrido administrativo. Tampoco se declararon esos flujos verificados por este trabajo. Las suites existentes de Account sí conservan sus regresiones financieras y de autorización.

## Commits y límites

- `450aff1`: contratos y endpoints administrativos mínimos con pruebas.
- `e39490c`: frontend modular, acceso estático por Gateway y pruebas aisladas.
- `c36d2ff`: conservación del error HTTP del sandbox deshabilitado, con integración de seguridad.
- Cierre: `test(admin-web): verify real browser workflow and document operation`; identificador consultable con `git log -1 --oneline -- docs/reports/admin-web.md`.

Sin bloqueos pendientes para el alcance solicitado. Se conservan las limitaciones de contratos: movimientos administrativos globales, abono sin idempotencia pública y logout local sin revocación del JWT. La preparación de un administrador local queda como operación explícita del operador; el recorrido comprobado usa administradores exclusivos de pruebas. No se hizo push. No se incluyeron fotos, videos, claves o datos de sesión en los cambios del panel, ni se modificaron datos de desarrollo.
