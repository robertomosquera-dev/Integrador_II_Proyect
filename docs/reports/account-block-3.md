# Account / User Service — Bloque 3

**Estado: COMPLETO en las dos funcionalidades.** Limitación de verificación: diez
regresiones biométricas existentes omitidas por falta de `test/face.jpg`; no se
presentan como aprobadas. No se ejecutaron ambos procesos juntos ni se hicieron commits.

## Contratos y configuración

- Account valida RS256 con Spring Resource Server/Nimbus, issuer, audience, exp,
  UUID sub y tipos de principal_type/permissions. Identidad desde SecurityContext;
  headers antiguos y token administrativo ya no autentican. 401 sin autenticación
  válida, 403 sin tipo/permisos apropiados; propiedad sigue validándose en servicios.
- Permisos existentes: usuario GET `users.read`, escritura `users.update`, estado
  `users.status.update`; admin GET `admins.read`, escritura `users.status.manage`.
  Ser administrador no concede permisos implícitos.
- `PUT /internal/accounts/{userId}`, respuesta 200 AccountResponse. Body mínimo
  `ownerFullName`; email opcional para el evento existente. `X-Internal-Token`
  independiente de JWT, comparación constante y fallo cerrado si falta configuración.
  Bloqueo PostgreSQL por usuario: una Account, un SAVINGS “Cuenta bancaria”, cero/PEN,
  un historial y un evento; repetición/concurrencia no duplica ni reactiva cerrados.
- Registro confirma su commit antes del HTTP. Registro y login usuario completo
  agregan `accountProvisioningStatus: READY | PENDING`; error externo conserva usuario
  y éxito local. Login vuelve a solicitar idempotentemente. Sin columna nueva,
  transacción distribuida ni cambios en condiciones de emisión de tokens.
- Account: `ACCOUNT_JWT_PUBLIC_KEY=file:/ruta/public.pem`, `ACCOUNT_JWT_ISSUER`,
  `ACCOUNT_JWT_AUDIENCE`, `ACCOUNT_INTERNAL_TOKEN`. Issuer/audience deben coincidir
  con `ISSUER`/`AUDIENCE` del emisor. Solo clave pública; no requiere OIDC/JWKS.
  User Service: `ACCOUNT_BASE_URL`, `ACCOUNT_INTERNAL_TOKEN`,
  `ACCOUNT_CONNECT_TIMEOUT_SECONDS` (2), `ACCOUNT_READ_TIMEOUT_SECONDS` (5).
  Un intento HTTP, tiempos finitos positivos, sin reintentos automáticos ni logs del secreto.

## Archivos y evidencia

Rutas Java relativas a `account/src/main/java/com/bup/account/`:

- Nuevos: `infrastructure/security/{SecurityConfig,InternalTokenFilter,JwtCurrentUserAdapter}.java`,
  `infrastructure/controller/InternalAccountController.java`,
  `application/{dto/ProvisionAccountRequest,port/in/ProvisionAccountUseCase}.java`.
- Modificados: `application/service/{AccountService,ProductService}.java`,
  `application/port/{in/CreateProductUseCase,out/AccountRepositoryPort}.java`,
  `infrastructure/persistence/adapter/JpaAccountRepositoryAdapter.java`,
  `infrastructure/{controller/AdminController,config/OpenApiConfig,event/AccountStatusChangeEvent}.java`,
  `account/pom.xml`, `account/src/main/resources/application.yaml`.
  Eliminados `AdminAccessGuard` y `StubCurrentUserAdapter`.
  Evento conserva contrato; sin email admite null y usa accountId como clave.
- Account tests: nuevos `AccountSecurityWebTest`, `AccountProvisioningIT`,
  `support/security/{TestAuth,TestSecurityConfiguration}`; adaptados helpers,
  MVC y flows existentes a bearer firmado/cadena real. Outbox real, solo Kafka externo simulado.
- User Service: nuevo `auth/account_client.py`; modificados `auth/{router,schemas,service}.py`
  y `security/tokens.py` (email firmado opcional para eventos). Pruebas nuevas
  `test/test_account_{client,provisioning}.py`; modificados `test/conftest.py` y
  `test/test_{auth_service,auth_router,register_user_integration,login_lockout,user_activation}.py`.

## Ejecución real

- TDD: endpoint ausente → 404; cliente ausente → error de importación; primera prueba
  JWT no compiló por clases nuevas ausentes. Durante implementación se reprodujeron
  y corrigieron respuestas HTTP malformadas y timeouts no finitos. Después, grupos
  afectados verdes (88 y 45 casos Account; 22 aprobados/1 omitido User).
- Cierre Account: **una ejecución `./mvnw clean verify`**, BUILD SUCCESS:
  **181 unitarias/MVC + 90 integraciones**, cero fallos/errores/omitidas.
  XML revisados: 33 clases descubiertas, ninguna duplicada entre Surefire/Failsafe.
- User Service, PostgreSQL 16 aislado, claves RSA de pruebas y fixtures existentes:
  `.venv/bin/python -B -m pytest -q -rs test/test_account_client.py test/test_account_provisioning.py test/test_auth_service.py test/test_auth_router.py test/test_register_user_integration.py test/test_login_lockout.py test/test_liveness_services.py test/test_device_change.py test/test_user_activation.py`
  → **81 aprobadas, 10 omitidas, cero fallos**. Se verificó visibilidad del registro
  confirmado desde conexión independiente antes de la llamada HTTP.
- Línea base: BD `user_service_test` inexistente (64 errores de preparación).
  Se preparó una BD desechable, sin escribir en desarrollo. Aparecieron 13 pruebas
  antiguas que omitían el código de activación o esperaban contratos anteriores;
  se adaptaron al código actual (código obligatorio, desafío 202, error de código 409),
  conservando las validaciones de producción. No se modificó biometría/cambio de dispositivo.

## Ejemplo mínimo

Con variables externas configuradas, datos válidos en `registro.json`, fotografía y
video válidos; para consultar resumen el usuario necesita el permiso existente `users.read`:

```sh
curl "$USER_SERVICE_URL/auth/register/user" -F 'request=<registro.json' \
  -F 'face=@foto.jpg' -F 'face_video=@prueba.mp4'
# Tras la activación existente, login; usar datos del mismo usuario/dispositivo.
curl "$USER_SERVICE_URL/auth/login/credentials/user" -H 'Content-Type: application/json' \
  --data @credenciales.json
curl "$ACCOUNT_URL/accounts/me/summary" -H "Authorization: Bearer $ACCESS_TOKEN"
```

Registro con Account caído devuelve éxito/PENDING; después, un login válido con
Account disponible devuelve READY sin repetir productos/eventos. Ese recorrido
con procesos reales queda para el bloque final.
