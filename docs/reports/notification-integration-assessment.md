# Evaluación de Notification e incorporación al flujo

Fecha: 2026-12-03. Estado: **evaluación terminada; integración pendiente de implementar**.

## Conclusión

Notification tiene una base aprovechable: correo mediante Resend, seis plantillas, dos consumidores de eventos de Account y una cola PostgreSQL con deduplicación, reintentos y recuperación. No hace falta reconstruirlo. El siguiente trabajo debería conectar el envío real de códigos de User Service y comprobar los eventos financieros de Account, conservando el camino del cliente **Gateway → Transaction → Account**.

La integración anterior de cuatro servicios no demuestra entrega de correos: su runner desactiva la publicación del outbox de Account y no levanta Notification ni Kafka. Las pruebas de Notification verificadas en esta revisión tampoco envían correos reales.

Este informe propone cambios; no los implementa ni habilita infraestructura. `notification/` figura íntegramente como **no versionado** en Git. También existe el cambio previo de espacios en AccountService.java. Se conservaron ambos estados y no se incorporaron a commits.

## 1. Funcionalidad encontrada

| Capacidad | Implementación actual | Alcance real |
|---|---|---|
| Bienvenida | `POST /notifications/welcome` | Envío HTTP síncrono, sin productor conectado desde User Service. |
| Código de verificación | `POST /notifications/verification-code` | Recibe el código y lo presenta; no lo genera ni valida. User Service aún no lo invoca. |
| Transferencia completada | Consumidor `transfer.events` | Prepara y persiste el correo para el evento `TRANSFER_COMPLETED` de Account. Sin endpoint público específico. |
| Cambio de estado de cuenta | Consumidor `account.status.changed` | Incluye apertura con previousStatus nulo y cambios posteriores. |
| Operación sospechosa | `POST /notifications/suspicious-transfer` | Entrada manual; no se encontró consumidor correspondiente en este servicio. |
| Resultado de fraude | `POST /notifications/fraud-result` | Entrada manual; no decide fraude ni interpreta resultados. Fuera del flujo actual de cuatro servicios. |
| Plantillas | Mustache, seis plantillas y parciales compartidos | Nombre de plataforma configurable, datos opcionales y escape HTML cubierto por pruebas. |
| Envío | `EmailService` → SDK Resend | Devuelve identificador del proveedor. Esto indica aceptación del proveedor, no recepción en la bandeja del usuario. |
| Documentación | `/v3/api-docs`, Scalar y alias `/docs` | Documentación propia; no está incorporada al selector del Gateway. |

No se encontró bandeja de notificaciones del usuario, historial consultable por API, push, SMS, preferencias ni seguimiento de rebotes/entrega final. No propongo incorporarlos para conectar este flujo.

El módulo usa Java 21, Spring Boot 4.1.1, JDBC, Flyway, PostgreSQL, Spring Kafka y Resend. Su paquete raíz es `com.bup.notification`. El perfil dev configura el puerto 8086; el perfil docker recibe `NOTIFICATION_PORT`. La imagen Docker declara 8086.

### Cola y recuperación existentes

`DeliveryInbox` inserta en `notification_delivery` con `ON CONFLICT DO NOTHING`. Deduplica por `(source_event_key, notification_type)`: usa eventId cuando está disponible y hash del topic/payload exacto para eventos antiguos sin identificador. Por tanto, el fallback no representa igualdad semántica de JSON y el mismo evento lógico con otro eventId puede volver a generar correo.

Los listeners persisten antes de retornar; no envían directamente. La inserción JDBC se confirma antes de que el listener termine normalmente, pero no hay una transacción distribuida PostgreSQL/Kafka. La repetición tras una caída se apoya en la deduplicación; falta comprobarlo con un broker real.

`DeliveryDispatcher` procesa lotes de hasta 20 filas con `FOR UPDATE SKIP LOCKED`. Los estados son `PENDING`, `SENT`, `DEAD` e `INVALID`. Reintenta con espera creciente, hasta 10 intentos por defecto. Usa el UUID de entrega como clave estable para Resend. Conserva SENT 30 días y DEAD/INVALID 90; no elimina PENDING por antigüedad.

Los cuatro endpoints HTTP **no pasan por esa cola**: mandan directamente al proveedor, devuelven 200 o 502 y carecen de la deduplicación y recuperación persistente del camino de eventos. No son contratos equivalentes.

## 2. Encaje con los servicios actuales

| Productor | Hecho y datos disponibles | Compatibilidad y brecha |
|---|---|---|
| User Service | Genera y persiste códigos de activación con vencimiento de cinco minutos; permite regenerarlos. | En ambos puntos existe el comentario pendiente de enviar el evento, sin cliente Notification ni publicación implementada. La plantilla está lista, la conexión no. |
| User Service | Activa usuarios y realiza login/aprovisionamiento. | No se encontró emisión de bienvenida. Recomiendo asociarla a activación confirmada, una sola vez, y no a cada login o reintento de aprovisionamiento. |
| Account | Outbox `transfer.events`: eventId, eventType, eventVersion, operationId, userId, email, nombre, amount, currency, date, source y destination. | Coincide en los campos que consume Notification; falta prueba de contrato con el payload completo del productor y entrega real. Notification no proyecta operationId, userId ni eventVersion en su DTO. |
| Account | Outbox `account.status.changed`: identidad del evento, cuenta/usuario, email, nombre, estados, fecha y motivo. | Consumidor existente. No valida tipo/versión y necesita asegurar destinatario correcto también en acciones administrativas. |
| Transaction | Outbox de solicitudes con transferId/status. | No contiene un contrato de correo ni datos de destinatario; no tiene relay equivalente en su implementación actual. No debe producir un segundo aviso financiero por el mismo movimiento. |
| Gateway | Rutas y documentos de User, Account y Transaction. | No tiene ruta hacia Notification. Esa ausencia es conveniente para mantener el envío como operación interna. |

El evento financiero actual está dirigido al **remitente**: Account obtiene su email del JWT reenviado por Transaction. No hay aviso al receptor implementado. No debe afirmarse que se notifican ambas partes. Además, Account no conserva email en su modelo de cuenta: conviene definir la fuente canónica del destinatario y qué hacer con JWT antiguos o sin email, sin confiar en direcciones arbitrarias del cliente.

Hay una diferencia documental concreta: Account produce **CIP** en source/destination; el comentario del DTO de Notification los describe como números de cuenta. El formato puede deserializar, pero debe corregirse la interpretación antes de mostrarlo como información financiera al usuario.

## 3. Brechas y cambios prioritarios

| Prioridad | Hallazgo comprobado | Cambio propuesto |
|---|---|---|
| P0 | Los endpoints manuales aceptan dirección y contenido sin autenticación configurada en el módulo; el pom no incorpora Resource Server/Spring Security. | Restringirlos a desarrollo o reemplazarlos por entrada interna autenticada. No exponer envío arbitrario por Gateway. Definir credencial de servicio, independiente de la credencial de Account. |
| P0 | User Service no entrega los códigos al canal de correo. | Conectar creación/regeneración con una solicitud durable de envío, después de confirmar usuario/código; añadir recuperación si Notification está caído. |
| P1 | El despachador mantiene una transacción y bloqueos durante llamadas a Resend, para todo el lote. | Separar reserva, HTTP y registro del resultado. Usar una reserva recuperable con vencimiento y protección frente a confirmaciones de un worker antiguo; conservar la clave estable y SKIP LOCKED. No liberar simplemente los bloqueos sin una reserva equivalente. |
| P1 | Captura cualquier Exception al enviar y actualizar; puede tratar un fallo local como fallo remoto. Los listeners también capturan Exception al deserializar. El JSON literal `null` deja event nulo y termina en NPE fuera de ese catch. | Capturar errores de comunicación/deserialización específicos; validar objeto nulo y contrato antes de usarlo. Los defectos locales deben seguir siendo visibles, no clasificarse todos como indisponibilidad o JSON inválido. |
| P1 | `formatAmount` fuerza dos decimales; el flujo admite cuatro. | Conservar el importe significativo en la presentación: una transferencia válida de 0.0001 no puede mostrarse como 0,00. No cambiar reglas financieras para resolver un problema de plantilla. |
| P1 | La fecha del evento es LocalDateTime, sin zona. | Acordar la semántica temporal y presentación. Preferir en un contrato versionado un instante/offset explícito; no reinterpretar el contrato existente silenciosamente. |
| P1 | La aceptación HTTP y el camino por eventos ofrecen garantías distintas. | Hacer que las entradas internas nuevas encolen con eventId estable y respondan 202 solo tras persistir. Mantener/adaptar los endpoints de prueba de forma explícita, sin cambiar silenciosamente sus respuestas. |
| P1 | Falta prueba Account → broker → Notification; los DTO no validan eventVersion y se admite legacy sin eventType/eventId. | Pruebas con el JSON real de Account y un contrato versionado. Mantener compatibilidad legacy deliberada durante la transición y exigir identificadores en eventos nuevos. |
| P2 | JDBC de consultas y reglas de entrega están juntos en servicios; la configuración PostgreSQL está duplicada en tests. | Extraer repositorio JDBC y operaciones transaccionales locales entre beans; centralizar infraestructura de pruebas. No introducir interfaces por clase ni otra arquitectura. |
| P2 | `DeliveryFlowIT` queda fuera del ciclo normal; no hay Failsafe en el pom. El test `NotificationApplicationTests` necesita Docker dentro de `mvn test`. | Organizar unit/, integration/, config/ y provider/; Surefire para *Test sin Docker y Failsafe para *IT. Reutilizar las tres pruebas persistentes existentes. |
| P2 | README/comentarios describen Kafka como futuro y dicen que Account no emite eventType, aunque ya hay consumidores y el productor sí lo envía. | Actualizar documentación con el estado real y separar aceptación del proveedor de entrega al destinatario. |

Antes de producción también deben quedar explícitos los timeouts de conexión/lectura del SDK: el código actual construye `Resend(apiKey)` sin configurarlos. No se verificaron sus valores por defecto. Revisar qué errores/payload se guardan, enmascarar identificadores en correos y logs, y definir retención: la cola almacena payload completo y HTML, además del email.

La deduplicación no garantiza «exactamente una vez». El borrado de SENT tras 30 días permite reenviar un evento antiguo; hay que separar la retención del contenido de la retención de su identificador de deduplicación. DELIVERY_RECOVERY.md también menciona una ventana de idempotencia de Resend: esa vigencia externa no se verificó aquí y no debe convertirse en una garantía permanente del diseño.

## 4. Incorporación recomendada, por etapas

### Etapa 1: códigos y bienvenida de User Service

1. Mantener generación, vencimiento, uso y regeneración del código en User Service. Notification solo presenta y entrega lo que recibe del productor autorizado.
2. Guardar una intención de notificación junto al cambio local de usuario/código, en la misma transacción. Un outbox pequeño en User evita perder el correo entre el commit y el envío. No enviar HTTP mientras se retiene esa transacción.
3. Entregarla a una entrada HTTP **interna**, autenticada, de Notification, que reutilice DeliveryInbox y responda 202 al confirmar la cola. Usar un eventId estable en cada reintento; una regeneración legítima es otra intención con otro identificador.
4. Incluir propósito, fecha de emisión y vencimiento real. Suprimir envíos caducados o superados por una regeneración mediante un contrato acordado con User. El reintento no debe volver a activar un código anterior ni fabricar códigos nuevos. Definir retención corta y acceso restringido para payload/HTML con códigos; no heredar automáticamente los 30/90 días de los avisos informativos. Conservar por separado los identificadores necesarios para deduplicar.
5. Emitir bienvenida al confirmar la activación, con deduplicación propia. El correo de cuenta abierta que ya produce Account es un hecho distinto; acordar si se enviarán ambos para evitar mensajes redundantes.

La autenticación entre servicios es necesaria porque el usuario todavía no tiene JWT al registrarse/activarse. No se resuelve exigiéndole el mismo Bearer de una operación personal ni dejando público el envío de códigos. La credencial y la dirección canónica provienen del backend, nunca de headers de identidad ni de una instrucción de correo libre del cliente.

### Etapa 2: eventos de Account ya existentes

Conservar `transfer.events` y `account.status.changed` y conectar el transporte ya diseñado en Account/Notification. Kafka está en estos módulos, pero la entrega quedó fuera del cierre anterior de plataforma: habilitarla y probarla sería una fase nueva, no algo ya demostrado ni ejecutado en este informe.

```text
Cliente → Gateway → Transaction → Account → ledger + outbox
                                              ↓
                                    relay → Kafka → Notification
                                                      ↓
                                         PostgreSQL → Resend
```

Account debe seguir siendo el único productor del aviso de dinero movido. Un éxito financiero puede preceder a la recuperación del estado local de Transaction: el correo confirma el movimiento de Account, no un estado de solicitud que Notification no conoce. Conservar operationId para correlación y observación. No ejecutar consultas de saldo, cambios de estado ni otra transferencia para enviar el correo.

Si se mantiene la decisión de no desplegar Kafka, la alternativa es reutilizar el outbox de Account con entrega HTTP interna durable hacia Notification. Requiere adaptar y probar su relay; no basta con llamar al endpoint desde el controller. Elegir **un transporte por hecho**, evitando dos caminos de envío concurrentes. No propongo implementar ambas variantes.

### Etapa 3: documentación y prueba conjunta

Mantener el runner `scripts/account-e2e.sh` y AccountUserSystem. Ampliarlo cuando se autorice esta integración: añadir Notification y su base aislada, el transporte elegido y la comprobación de la entrega. No crear otro runner ni escribir en bases de desarrollo.

No añadir `/api/notification/**` público solo para probar el envío. Si se necesita consultar su OpenAPI desde Gateway, utilizar documentación operativa con acceso restringido y ocultar las operaciones de envío del documento público del cliente. Compartir BearerAuth solo corresponde a endpoints que realmente validen ese JWT; hoy Notification no lo hace.

## 5. Contrato y criterios para el siguiente trabajo

La siguiente especificación debería fijar eventId, eventType, eventVersion, productor y correlación; dirección/nombre resueltos por el productor; datos específicos de plantilla; occurredAt y, para códigos, expiresAt. operationId debe viajar en avisos financieros. No transportar JWT, claves, contraseña o biometría. La clave del proveedor debe permanecer solo en Notification.

Aplicar CDD/SDD/TDD: aprobar esos contratos antes de cambios y escribir primero pruebas que reproduzcan cada brecha. Criterios mínimos:

- Registro y regeneración envían el código persistido correcto; activar o validar sigue perteneciendo a User. Caída de Notification no pierde la intención ni revierte un registro confirmado.
- Código vencido o sustituido no se envía como vigente. Los reintentos conservan eventId y la bienvenida aparece una vez por activación.
- Transferencia por Gateway/Transaction conserva saldos e idempotencia y produce un único aviso lógico desde Account, incluso con replay y repetición del evento.
- Probar el payload completo actual de Account, campos adicionales, versión desconocida, eventType incorrecto, email ausente, JSON mal formado y JSON `null`.
- Probar 0.0001, importes con cuatro decimales, CIP frente a cuenta, zona horaria y escape HTML.
- PostgreSQL 16 real para restricciones, reserva concurrente, recuperación tras caída y cola DEAD/INVALID. Sin transacciones retenidas durante la llamada al proveedor.
- Autenticación interna negativa/positiva y rechazo del envío arbitrario desde Gateway.
- Separar aceptación del proveedor, recepción final en un buzón de pruebas autorizado y deduplicación local. No marcar un correo «recibido» únicamente porque Resend devolvió un identificador.

## 6. Verificaciones realizadas y límites

Se revisaron producción, configuración, migración, plantillas y pruebas de Notification; los contratos/outbox de Account; los puntos de activación de User; el outbox de Transaction; Gateway y el runner/informe de integración existente. No se modificó código productivo ni se desplegó Kafka.

Ejecutado desde `notification/` con JDK 21:

| Comando | Resultado real |
|---|---|
| `./mvnw -o test` inicial | No pudo resolver jmustache 1.16 y resend-java 4.23.0 porque aún no estaban en la caché local. No fue fallo de pruebas. |
| `./mvnw test` | **52 aprobadas**, cero fallos, errores u omisiones. Descargó las dependencias ya declaradas, sin cambiar versiones ni pom. Incluye arranque con PostgreSQL 16; listeners desactivados. |
| `./mvnw -o -Dtest=DeliveryFlowIT test` | **3 aprobadas**, cero fallos, errores u omisiones. PostgreSQL 16 y Flyway reales; EmailService simulado y listener llamado directamente. |

Las tres integraciones comprueban deduplicación, reintento con la misma clave de proveedor y persistencia de payload mal formado. No prueban un broker, reconocimiento de offsets, concurrencia de varios workers, expiración de códigos ni la aceptación/recepción real de Resend. Los 52 tests normales tampoco prueban la compatibilidad con todos los campos que hoy emite Account.

No se enviaron correos reales, no se utilizó una credencial real de Resend, no se modificaron bases de desarrollo y no se incorporó el módulo no versionado a Git. Este documento sirve como base del siguiente alcance; no declara integrada la entrega de notificaciones.

## Referencias del repositorio

- [NotificationController](../../notification/src/main/java/com/bup/notification/controller/NotificationController.java), [NotificationService](../../notification/src/main/java/com/bup/notification/service/NotificationService.java) y [EmailService](../../notification/src/main/java/com/bup/notification/service/EmailService.java).
- [DeliveryInbox](../../notification/src/main/java/com/bup/notification/service/DeliveryInbox.java), [DeliveryDispatcher](../../notification/src/main/java/com/bup/notification/service/DeliveryDispatcher.java), [migración](../../notification/src/main/resources/db/migration/V1__notification_delivery.sql) y [recuperación documentada](../../notification/DELIVERY_RECOVERY.md).
- [Consumidor de transferencias](../../notification/src/main/java/com/bup/notification/listener/TransferEventsListener.java), [consumidor de estados](../../notification/src/main/java/com/bup/notification/listener/AccountStatusChangedListener.java) y [pom de Notification](../../notification/pom.xml).
- [TransferCompletedEvent de Account](../../account/src/main/java/com/bup/account/application/dto/TransferCompletedEvent.java), [productor de transferencias](../../account/src/main/java/com/bup/account/infrastructure/event/TransferEventsEvent.java) y [servicio financiero](../../account/src/main/java/com/bup/account/application/service/TransferService.java).
- [Activación de User](../../user_service/users/service.py), [outbox de solicitudes de Transaction](../../Transaction/src/main/java/com/integrador/transaction/service/TransferTransactionService.java) e [informe del cierre de plataforma](platform-integration.md).
