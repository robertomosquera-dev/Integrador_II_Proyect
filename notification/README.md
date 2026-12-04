# Plantillas de correo — Notification Service

Plantillas Mustache (`{{variable}}`) que renderiza `EmailTemplateRenderer`. Solo presentan los
datos que llegan en el evento: aquí no se genera, calcula ni valida nada.

## Estructura

```
templates/email/
├── partials/
│   ├── header.mustache             encabezado, branding y hoja de estilos común (abre el documento)
│   ├── footer.mustache             pie, aviso de mensaje automático y contacto (cierra el documento)
│   ├── operation-details.mustache   bloque de datos de la operación (monto, fecha, origen, destino)
│   ├── reason.mustache              alerta con el motivo informado por el servicio productor
│   └── button.mustache              botón de acción, solo si el evento aporta enlace y etiqueta
├── welcome.mustache
├── verification-code.mustache
├── account-status-changed.mustache
├── transfer-completed.mustache
├── transfer-under-review.mustache
└── fraud-review-result.mustache
```

Todo el CSS vive en `src/main/resources/templates/email/partials/header.mustache`; las plantillas concretas solo componen bloques.
Las variables opcionales se envuelven en secciones (`{{#reason}} … {{/reason}}`): si el evento no
trae el dato, el bloque no se dibuja.

## Variables

| Variable | Origen | Plantillas |
|---|---|---|
| `platformName` | configuración (`notification.email.platform-name`) | todas |
| `supportEmail` | configuración (`notification.email.support-email`), opcional | todas (pie) |
| `userName` | consulta canónica de User Service | todas (opcional; sin él el saludo queda en «Hola,») |
| `verificationCode` | User Service | `verification-code` |
| `purpose` | User Service, opcional | `verification-code` |
| `expiresIn` | User Service, opcional | `verification-code` |
| `amount`, `currency` | evento de la operación | transferencias y resultado de revisión |
| `date` | evento de la operación | transferencias y resultado de revisión |
| `source`, `destination` | evento de la operación | transferencias y resultado de revisión |
| `reason` | Fraud Service, opcional | `transfer-under-review`, `fraud-review-result` |
| `fraudResult` | Fraud Service | `fraud-review-result` |
| `actionUrl`, `actionLabel` | placeholder, aún no definido por el dominio | todas (botón opcional) |

Notas:

- `expiresIn` muestra el `expiresAt` persistido, con fecha absoluta y zona. La plantilla nunca extiende
  vencimientos.
- `fraudResult` se muestra tal cual llega, con estilo neutro: Notification Service no interpreta ni
  clasifica el resultado.
- `date` y `amount` se formatean en Notification conservando la zona explícita y hasta cuatro decimales.
  `source` y `destination` representan CIP, no números de cuenta.
- `actionUrl` / `actionLabel` son un punto de extensión: mientras el evento no los aporte, el botón
  simplemente no aparece.

## Compatibilidad

Maquetación con tablas, estilos críticos en línea, hoja de estilos embebida para el responsive
(`max-width: 620px`) y ancho de 600 px. Sin imágenes remotas, fuentes web ni JavaScript.

## Cambiar el nombre de la plataforma

Ninguna plantilla escribe el nombre: todas usan `{{platformName}}`. Se cambia en
`application.yaml` (`notification.email.platform-name`) o con la variable de entorno
`PLATFORM_NAME`.

## Integración durable actual

Producción consume `user.verification.requested`, `user.lifecycle.events`, `transfer.events` y `account.status.changed`; no usa los endpoints manuales. Contratos y política detallada en `../docs/specs/notification-integration.md` y `DELIVERY_RECOVERY.md`.

`DeliveryInbox`/repositorio persisten antes del ack. Reserva, llamada externa y confirmación están separadas. `EmailService` conserva la frontera Resend y usa transporte HTTP configurable para disponer de timeouts, Retry-After y simulación HTTP sin reflexión sobre APIs privadas del SDK. El cuerpo completo se congela antes del envío.

Configuración externa: `SPRING_DATASOURCE_URL`, `SPRING_DATASOURCE_USERNAME`, `SPRING_DATASOURCE_PASSWORD`, `KAFKA_BOOTSTRAP_SERVERS`, `USER_SERVICE_URL`, `NOTIFICATION_INTERNAL_TOKEN`, `RESEND_API_KEY`, `RESEND_FROM_EMAIL`, `NOTIFICATION_PORT`. Opcionales: `NOTIFICATION_DELIVERY_POLL_MS`, `NOTIFICATION_DELIVERY_MAX_ATTEMPTS`, `NOTIFICATION_DELIVERY_LEASE`, `NOTIFICATION_HTTP_TIMEOUT`, `NOTIFICATION_LEGACY_ZONE`, `PLATFORM_NAME`, `SUPPORT_EMAIL`. Para desarrollo reproducible solamente: `RESEND_URL` apunta a la frontera HTTP simulada del runner.

`/docs`, `/scalar` y `/v3/api-docs` son operativos y requieren `X-Notification-Token`. Los endpoints manuales están ocultos del documento y requieren perfil dev, `notification.manual.enabled=true` y esa credencial. No se enrutan por Gateway ni deben usarse como alternativa productiva.

Pruebas: `./mvnw test` ejecuta unitarias sin Docker; `./mvnw verify` añade *IT con PostgreSQL16 y apache/kafka:3.7.0 reales. La frontera Resend es la única simulada en las integraciones de entrega. El envío real es opt-in y limitado a un correo técnico: `NOTIFICATION_ALLOW_REAL_EMAIL=1 ../scripts/account-e2e.sh resend`, con las tres variables externas de proveedor/destinatario autorizadas. Si faltan, queda omitido. No acredita recepción en buzón.

## Prueba manual con configuración local

Copiar `.env.example` a `.env.local` (ignorado, permisos 600) y completar la clave y el buzón autorizado en un editor local. El remitente de ejemplo es `LlamaBank <notificaciones@rbcode.xyz>`. No poner claves en argumentos ni exportarlas a las terminales de los otros servicios.

Desde la raíz: `NOTIFICATION_ALLOW_REAL_EMAIL=1 ./scripts/account-e2e.sh resend`. Solo ese modo carga automáticamente `notification/.env.local`; el archivo, si existe, tiene precedencia sobre las variables del entorno. Usa Java 21 o superior, elimina `RESEND_URL` y ejecuta una única prueba técnica dirigida a `NOTIFICATION_TEST_RECIPIENT`. No requiere DB/Kafka ni ejecuta registro, activación o transferencia. Las pruebas normales no cargan ese archivo y conservan su frontera HTTP simulada.

Arranque manual de los seis procesos, requisitos pendientes y comprobaciones sin envío: [resend-manual-test.md](../docs/reports/resend-manual-test.md). No se verificó envío real ni recepción en buzón durante esta preparación.

## Defaults efectivos para IDE/Maven

El perfil predeterminado es `dev` y `application-dev.yml` ya contiene la configuración académica completa y sobrescribible. Desde `notification/`: `./mvnw spring-boot:run`, sin cargar dotenv ni exports. Las pruebas seleccionan `test` y simulan Resend. El archivo `.env.local` se conserva para el modo técnico opt-in anterior; no es necesario para arrancar Spring en dev. Tabla de servicios, perfiles, working directories y resultados: [development-defaults.md](../docs/reports/development-defaults.md).
