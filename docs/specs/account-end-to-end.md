# Account + User Service: prueba conjunta del bloque 4

## Alcance

Demostrar con ambos procesos y HTTP real: (1) registro, activación, login y lectura
de Account/productos; (2) registro con Account detenido y aprovisionamiento al login;
(3) financiación sandbox autorizada, transferencia idempotente, saldo, resumen, historial,
detalle, aislamiento por propietario y rechazo sin bearer. No se simulan clientes HTTP,
repositorios, transacciones ni validación JWT. Outbox se conserva; el Kafka externo queda
sin entrega durante la prueba.

## Contratos actuales comprobados

- User Service: `POST /auth/register/user` requiere multipart `request`, `face` y
  `face_video`, crea usuario `INACTIVE` y devuelve `id`, pero la activación requiere
  `PATCH /auth/users/{id}/verify?code=...`. El código se persiste; no se encontró un
  emisor de correo/SMS que lo entregue. Login credencial requiere document/password/mac_id;
  dispositivo desconocido responde 202 y exige su flujo de cambio antes de emitir JWT.
- JWT RS256 de User Service lleva UUID `sub`, principal_type, permissions, names,
  issuer/audience y expiración. Account valida la firma con clave pública, issuer,
  audience, exp y claims requeridos. Aprovisionamiento viaja por PUT interno con secreto.
- Account expone resumen, lista de productos, `POST /transfers` con `Idempotency-Key`,
  historial paginado y detalle por productId/operationId. El abono sandbox está en
  `/admin/products/{id}/credit`; debe ser una función explícitamente habilitada y exigir
  `users.status.manage`.
- `ProductResponse` omitía el número de cuenta que `TransferRequest` requiere para
  identificar el producto origen. Se añade `cardNumber` a la respuesta propia de producto;
  no se alteran requests de transferencia.

## Ejecutor y datos

Un único runner Python de pruebas crea PostgreSQL aislados para cada proceso y Redis
efímero; genera una pareja RSA en directorio temporal y configura misma issuer/audience
y token interno aleatorio. Prepara permisos existentes en User Service y arranca procesos
locales. El fixture real de Account con Testcontainers/Flyway se mantiene para integraciones
del servicio; el runner conjunto requiere Docker local. Prueba rutas, no consulta DB para
IDs de cliente; solo consulta el código de activación almacenado como sustituto temporal
del canal de entrega de código, que aún no aparece implementado. Kafka queda sin broker y
los tiempos iniciales del scheduler se configuran fuera del proceso de prueba.

Las rutas de registro exigen rostro y PAD: no se acepta simularlos. Faltan los recursos
anteriores `user_service/test/face.jpg`, `face_2.png`, `face_3.jpg` y un video con rostro
bona fide que el modelo anti-spoof actual acepte. El runner debe fallar claramente cuando
faltan; un rostro sintético puede servir para detectar/alinear, pero no demuestra prueba
de vida genuina. Sin recurso reutilizable legítimo no se declarará aprobada la biometría.

## Criterios y ejecución

- Con recursos PAD válidos: registro devuelve READY y las rutas muestran una sola SAVINGS;
  login repetido no duplica cuenta/producto/evento.
- Account apagado: registro persiste usuario y devuelve PENDING; al restaurarlo, login
  válido devuelve READY; repetición no duplica.
- Dos usuarios autenticados: financiar solo con sandbox explícitamente habilitado,
  transferir/idempotencia, saldos y consultas coherentes; producto ajeno denegado y
  petición sin token con 401.
- Bloquear la ruta sandbox por defecto y habilitarla solo en desarrollo/pruebas. El
  scheduler de outbox admite apagado por configuración y se deja apagado en el runner.
- Ejecutar `./mvnw clean verify`, regresiones User Service y `./scripts/account-e2e.sh`
  (paquete Account, regresiones Python sin dobles biométricos omitidos, luego los dos
  servicios con HTTP real). El estado
  final depende de recorridos reales y de poder aportar/validar los recursos biométricos.
