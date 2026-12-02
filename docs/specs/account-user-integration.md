# Account / User Service — Bloque 3

Alcance: JWT y aprovisionamiento inicial, sin revocación distribuida, Gateway, broker,
biometría nueva ni cambios de transferencias/ledger. Sin commits ni prueba conjunta de procesos.

## Contratos encontrados y decisiones

- User Service emite RS256 (`security/tokens.py`), sub UUID textual, jti, principal_type
  user/admin, names, permissions list[str], iss/aud string, iat/exp numéricos. JWT no
  contiene email actualmente; se añade como claim opcional firmado para conservar
  los destinatarios de eventos. Login usuario usa document/password/mac_id, también
  existe login facial. Estado, contraseña, dispositivo, PAD y sesiones siguen validándose.
- Account usaba cabeceras de identidad y token administrativo compartido; se eliminan
  como credenciales externas. Spring Resource Server/Nimbus valida RS256, issuer,
  audience, expiración, sub y tipos de claims. Clave pública PEM externa, sin privada
  ni descubrimiento OIDC obligatorio. Identidad de SecurityContext.
- Permisos existentes: user GET → users.read; escritura → users.update; estado →
  users.status.update. Admin GET → admins.read; escritura administrativa →
  users.status.manage. Cada regla exige también principal_type correcto. 401 sin
  autenticación válida, 403 sin autorización; propiedad en servicios se conserva.
- PUT /internal/accounts/{userId}, X-Internal-Token externo, distinto de bearer.
  Body ownerFullName obligatorio; email opcional, enviado por User Service para el
  evento existente. Sin email, evento con email null y clave de partición accountId;
  no se inventa una dirección. Comparación constante del secreto, fallo cerrado.
- Aprovisionamiento reutiliza alta/historial/evento/producto SAVINGS, alias Cuenta
  bancaria, cero/PEN. Bloqueo transaccional PostgreSQL por usuario y unicidad existente:
  repetición/concurrencia no duplica ni reactiva. Respuesta 200 AccountResponse.
- Registro: confirmar transacción local antes del PUT. Respuesta satisfactoria agrega
  accountProvisioningStatus READY/PENDING (sin columna nueva). Fallo externo no revierte
  usuario. Login usuario completo (credenciales o facial) reintenta una vez tras todas
  las validaciones y cache de sesión; no aplica a admin ni al desafío de dispositivo.
- Cliente HTTP acotado por timeout de conexión/respuesta, sin retries automáticos.

## Pruebas y aceptación

Antes de implementar: pruebas rojas JWT/interno y cliente HTTP. Después: permisos y
claims malformados, headers falsificados, aprovisionamiento/replay/concurrencia con
PostgreSQL; registro confirmado antes del HTTP, READY/PENDING y login recuperable.
Claves de prueba generadas, nunca copiar privadas reales. Helpers de tests usan
bearer firmado/contexto verificado y cadena Security real, sin bypass en producción.
Solo se simula HTTP externo; conservar validaciones biométricas y fixtures actuales.

Variables: Account ACCOUNT_JWT_PUBLIC_KEY (recurso PEM), ACCOUNT_JWT_ISSUER,
ACCOUNT_JWT_AUDIENCE, ACCOUNT_INTERNAL_TOKEN; User Service ACCOUNT_BASE_URL,
ACCOUNT_INTERNAL_TOKEN, ACCOUNT_CONNECT_TIMEOUT_SECONDS, ACCOUNT_READ_TIMEOUT_SECONDS.
Verificar grupos afectados; cierre Account `./mvnw clean verify` una vez, User Service
tests de integración/registro/login y regresiones directas; resultados en informe breve.
