# Informe de integración Gateway

**Estado: INCOMPLETO.** El HTTP 400 quedó corregido y los tres recorridos reales aprobaron. Una regresión de identidad quedó omitida porque requiere una tercera identidad facial distinta que no está disponible entre los recursos autorizados.

## Causa y corrección del HTTP 400

La captura técnica de la solicitud saliente confirmó que el cliente JDK del `RestClient` del Gateway intentaba h2c sobre `http://`, enviando `Upgrade: h2c` y `Connection: Upgrade, HTTP2-Settings`. Uvicorn esperaba HTTP/1.1 y rechazaba esa negociación con 400 antes de procesar el body. El multipart sí tenía `Content-Type` y boundary válidos; el Gateway lo enviaba con `Transfer-Encoding: chunked`, sin `Content-Length` simultáneo.

El Gateway ahora usa HTTP/1.1 para upstream y elimina `HTTP2-Settings` junto con los headers de upgrade en las dos rutas de servicio. La regresión pasó de fallar con h2c a completar un registro contra Uvicorn real. El relay TCP de prueba reenvía los bytes sin transformarlos y solo observa método, ruta y headers de framing; nunca guarda ni muestra body, archivos ni credenciales.

## Resultado de los recorridos reales

- **Registro y cuenta inicial — aprobado:** registro con foto/video, activación, login de credenciales y facial, `READY`, consulta de resumen/productos y login repetido sin duplicados.
- **Recuperación `PENDING → READY` — aprobada:** segundo registro con Account temporalmente detenido quedó confirmado como `PENDING`; al reanudar Account y hacer login válido pasó a `READY`, sin duplicados al repetirlo.
- **Transferencia y consultas — aprobado:** dos usuarios autenticados; financiación autorizada, transferencia con `Idempotency-Key`, replay sin segundo movimiento, resumen, historial y detalle; acceso al producto ajeno, falta de token y falta de permisos fueron rechazados.

Se usaron procesos y HTTP reales para User Service, Gateway y Account; bases PostgreSQL de Testcontainers separadas y biometría real. El outbox siguió real, con entrega desactivada; no se inició Kafka. Los contenedores preexistentes `postgres_db` y `redis` permanecieron intactos y activos.

## Pruebas

- `./account/mvnw clean verify` — aprobado: **182 Surefire + 90 Failsafe = 272**. El informe anterior señaló 90 porque reflejó el resumen de Failsafe y omitió Surefire.
- `JAVA_HOME=/home/robert/.sdkman/candidates/java/25.0.4-amzn PATH=/home/robert/.sdkman/candidates/java/25.0.4-amzn/bin:$PATH ./account/mvnw -f gateway/pom.xml clean verify` — aprobado: **5 pruebas**.
- `./scripts/account-e2e.sh` con las tres variables biométricas externas — aprobado: **1 flujo conjunto**; incluye las regresiones User Service: **91 aprobadas, 1 omitida**.
- `test_face_login_rejects_different_person_through_http` pasó usando `phone_false.jpeg` y el video real, sin sustituir la verificación PAD.
- Omitida: `test_face_login_matches_only_its_registered_account_through_http` necesita una tercera persona (`face_4.jpeg`) para su matriz de tres identidades. `phone_true.jpeg` y `phone_video.mp4` son de la persona legítima; `phone_false.jpeg` aporta la segunda persona. Un fotograma del video no puede representar una tercera identidad. No cambié el escenario ni reutilicé identidades.

## Git y repetición

`phone_true.jpeg`, `phone_false.jpeg` y `phone_video.mp4` existen solo como recursos locales ignorados. Las tres rutas exactas están en `.gitignore`; ninguna aparece en el índice ni en el historial de referencias local/remota consultado. Nunca fueron versionadas, así que no se necesitó filtrar historial. No se modificó `.dockerignore`: la imagen de Account usa el contexto `account/`, que excluye `docs/`; no hay imagen construida desde la raíz. No hice push.

Para repetir, exporta `ACCOUNT_E2E_FACE`, `ACCOUNT_E2E_FACE_OTHER` y `ACCOUNT_E2E_LIVE_VIDEO` con rutas locales, configura las variables existentes de los servicios y ejecuta `./scripts/account-e2e.sh` desde la raíz. El script requiere JDK 25. No guardes recursos biométricos, claves ni credenciales en el repositorio.

Commits de este bloque: `540e761` (exclusiones privadas), `0d99cd4` (transporte HTTP/1.1 y regresión Gateway), `93b92dd` (regresión Uvicorn real y recorrido). El informe se guarda en un commit separado. No se hizo push; las ramas remotas no necesitan limpieza para estos tres archivos.
