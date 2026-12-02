# Account Service: contexto y estrategia de pruebas

Fecha de revisión: 2026-12-01. Alcance: módulo `account/` del repositorio actual.

Este documento procede de una lectura estática. No se ejecutaron Maven, pruebas, aplicaciones ni contenedores durante esta etapa. La existencia de una prueba no acredita que pase. No se modificaron producción, pruebas ni dependencias.

Se buscaron instrucciones `AGENTS.md` en el repositorio y sus directorios ascendentes; no se encontraron. Los directorios `.agents/` y `.codex/` no contienen instrucciones disponibles. El `README.md` raíz describe User Service, no Account: no se utiliza para atribuir funcionalidades a Account. La fuente de verdad es `account/pom.xml`, sus fuentes y sus migraciones. Se omiten valores de credenciales, tokens y contraseñas, incluidos los de pruebas.

Convenciones de estado:

- **Implementado**: existe un camino ejecutable en el código; no implica verificación de ejecución en esta revisión.
- **Parcial**: existe infraestructura o parte del flujo, con un límite concreto indicado.
- **Propuesto**: trabajo futuro de este documento; no existe todavía ni constituye un requisito de producto confirmado.

## 1. Contexto del microservicio

### 1.1. Construcción y tecnologías comprobadas

| Elemento | Estado y versión | Evidencia |
| --- | --- | --- |
| Java | 21 | `account/pom.xml`: `java.version`; imagen Java 21 en `account/Dockerfile` |
| Spring Boot | 4.1.1 | Parent `spring-boot-starter-parent` en `account/pom.xml` |
| Construcción | Maven; distribución 3.9.16 y wrapper 3.3.4 | `account/.mvn/wrapper/maven-wrapper.properties`, `account/mvnw` |
| HTTP | Spring MVC; WebFlux está declarado y se usa `WebClient` en configuración | Starters de `pom.xml`, `infrastructure/config/ConfigClientUser.java`; no se observa un servidor de controladores reactivos |
| Persistencia | Spring Data JPA/Hibernate y JDBC con `JdbcTemplate` | `infrastructure/persistence/`, `infrastructure/event/JdbcAccountEventOutbox.java` |
| Base de datos | PostgreSQL; versión de servidor de producción no fijada aquí | Driver y perfiles `src/main/resources/application*`; los tests eligen `postgres:16-alpine` |
| Migraciones | Flyway, activado; SQL V1–V6 | `src/main/resources/application.yaml`, `src/main/resources/db/migration/` |
| Testing Spring | `spring-boot-starter-webmvc-test`, `spring-boot-testcontainers` | Dependencias de test de `pom.xml` |
| JUnit | API Jupiter, con pruebas parametrizadas y anidadas; versión heredada del BOM de Boot | Imports `org.junit.jupiter.*` en `src/test/java` |
| Mockito | `MockitoExtension`, `@Mock`, `@Captor`, `@MockitoBean`; versión heredada de Boot | Tests de servicios, eventos e integración |
| Aserciones | AssertJ; Hamcrest a través de MockMvc | Tests existentes |
| Testcontainers | 1.21.3, BOM explícito; módulos `postgresql` y `junit-jupiter` | `pom.xml` |
| Ejecutor | Maven Surefire; no hay Failsafe configurado | `pom.xml` |
| Kafka testing | `spring-kafka-test` declarado; no se observa uso de broker embebido ni contenedor Kafka | `pom.xml`, `src/test/java` |
| Otros | MapStruct 1.6.3, Lombok, Jackson (`tools.jackson`), ZXing core 3.5.1/javase 3.5.0, Springdoc Scalar 3.1.1 | `pom.xml`, mappers y generador QR |

Detalle de versiones heredadas: el POM de `spring-boot-dependencies:4.1.1` disponible en el caché Maven local declara Jupiter **6.0.3**, Mockito **5.23.0**, AssertJ **3.27.7**, Spring Framework/Spring Test **7.0.9** y Surefire **3.5.6**. No están fijadas directamente por Account ni se ejecutó un árbol de dependencias. Los imports `org.junit.jupiter` no significan por sí solos que el proyecto utilice JUnit 5. El BOM local también declara Flyway 12.4.0 y el driver PostgreSQL 42.7.13; la versión del driver no es la versión del servidor.

Surefire establece `api.version=1.44` para docker-java. No se encontró configuración propia de mock maker, archivo `junit-platform.properties`, perfil de test ni recursos bajo `src/test/resources`.

### 1.2. Responsabilidad y arquitectura actual

Account administra la relación bancaria del usuario, sus productos con saldo, transferencias internas entre productos, movimientos y auditoría de estados. No implementa autenticación, biometría, transferencias interbancarias ni un origen real de fondos externos.

La organización sigue puertos y adaptadores, con matices: los servicios tienen anotaciones Spring, algunos puertos usan `Page`/`Pageable` de Spring Data y `AccountService` inyecta directamente `UserClient`, aunque no lo utiliza. No se debe describir como una separación estricta de todos los frameworks.

Rutas relativas a `account/src/main/java/com/bup/account/`:

| Paquete | Función y clases representativas |
| --- | --- |
| `domain/model` | `Account`, `Product`, `ProductMovement`, `AccountStatusHistory`; enums y máquinas de estados |
| `application/port/in` | Interfaces de casos de uso: `CreateAccountUseCase`, `TransferMoneyUseCase`, `ChangeProductStatusUseCase`, etc. |
| `application/port/out` | Persistencia, usuario actual, publicación de eventos e idempotencia: `CurrentUserPort`, `ProductRepositoryPort`, `TransferExecutionPort`, etc. |
| `application/service` | `AccountService`, `ProductService`, `TransferService`, `AccountStatusHistoryService`, `ProductMovementService`, `ProductQrGeneratorService` |
| `application/dto`, `application/mapper`, `application/exception` | Records de entrada/salida/eventos, mappers MapStruct y `TransferRejectionException` |
| `infrastructure/controller` | Rutas MVC y `GlobalExceptionHandler` |
| `infrastructure/persistence/entity`, `repository`, `adapter` | Entidades JPA, interfaces Spring Data, adaptadores JPA y `JdbcTransferExecutionAdapter` |
| `infrastructure/mapper` | Conversión dominio–persistencia, incluyendo asociaciones |
| `infrastructure/event` | Adaptadores de eventos, outbox JDBC, dispatcher y scheduler |
| `infrastructure/security` | Identidad simulada y guardia administrativa |
| `infrastructure/client`, `config`, `utils` | Cliente de usuarios incompleto, beans Kafka/WebClient/OpenAPI y generación de códigos |

`AccountApplication` activa Spring Boot y scheduling con `@EnableScheduling`.

### 1.3. Modelo, relaciones y restricciones

| Modelo / tabla | Relaciones y restricciones implementadas |
| --- | --- |
| `Account` / `accounts` | Una cuenta por `user_id` mediante unicidad SQL. UUID del usuario externo, sin FK a una tabla de usuarios local. Nombre del titular, estado y fechas. La cuenta no tiene saldo ni CIP. |
| `Product` / `products` | Muchos productos por cuenta; FK `account_id`. Tipo `SAVINGS` o `CHECKING`, alias, saldo `numeric(19,4)`, moneda, estado, CIP de 20 dígitos y `cardNumber` de 16 caracteres. CIP y tarjeta únicos en SQL. |
| `ProductMovement` / `account_movements` | Muchos movimientos por producto. `operationId`, tipo de operación, `DEBIT`/`CREDIT`, importe, saldo posterior y CIP de contraparte. Unicidad `(operation_id, product_id, direction)`. |
| `AccountStatusHistory` / `account_status_history` | Muchos registros por cuenta; estado anterior nullable, nuevo estado, motivo, actor UUID y fecha. El alta registra `null → ACTIVE`. |
| `TransferExecutionEntity` / `transfer_execution` | Clave de idempotencia global de hasta 64 caracteres como PK; usuario, origen, destino, importe, operación resultante y fecha. `operation_id` único; importe positivo mediante CHECK de V5. Escritura por JDBC. |
| `AccountEventOutboxEntity` / `account_event_outbox` | Evento, tema, clave, tipo/versión, correlación, JSONB, fechas e intentos. V6 valida versión e intentos y restringe temas; índices parciales para pendientes/publicados. Escritura por JDBC. |

Las relaciones JPA son unidireccionales y `ManyToOne(fetch=LAZY)` desde producto, movimiento e historial. Los UUID de entidades principales se generan con JPA; timestamps de creación/actualización se gestionan con Hibernate. Los adaptadores hacen `saveAndFlush` en altas y en actualización de cuenta; producto se actualiza con `save`.

Reglas efectivas y límites:

- `Account.open()` solo admite estado inicial nulo; activa la cuenta. Cerrar registra `closedAt`.
- `AccountStatus`: `ACTIVE → INACTIVE/SUSPENDED/CLOSED`; `INACTIVE → ACTIVE/SUSPENDED/CLOSED`; `SUSPENDED → ACTIVE/INACTIVE`; `CLOSED` sin salidas. Mismo estado y destino nulo se rechazan.
- El propietario solo puede alternar `ACTIVE ↔ INACTIVE`; el administrador utiliza la máquina completa. `SUSPENDED → CLOSED` no está permitido directamente.
- `Product.open()` requiere estado y saldo nulos; fija `ACTIVE` y saldo cero. Moneda de creación fijada en `PEN`.
- Máximo **tres productos activos por cuenta**, sumando ambos tipos. La regla está en `ProductService`, no en un CHECK SQL.
- `ProductStatus`: `ACTIVE ↔ INACTIVE`; ambos pueden pasar a `CLOSED`; cerrado no se reabre. Cerrar exige saldo exactamente cero y registra fecha.
- Crear/reactivar/cambiar estado de producto requiere cuenta activa. Cambiar alias comprueba propiedad y cuenta activa; no exige explícitamente producto activo.
- Alias: cambio validado en dominio como no vacío y máximo 255; creación validada por el request HTTP. El builder del dominio no aplica automáticamente todas las validaciones del request.
- `addCip` valida 20 dígitos. `addCardNumber` comprueba longitud 16 y que no exista; no comprueba explícitamente solo dígitos y no controla nulo antes de `length()`.
- Las migraciones no incluyen CHECK de saldo no negativo ni CHECK de importe positivo en `account_movements`. La protección de débitos está en el UPDATE condicional y en el servicio; no atribuir estas garantías al esquema completo.

Evidencia: `domain/model/*.java`, `infrastructure/persistence/entity/*.java`, `db/migration/V1__init.sql` a `V6__account_event_outbox.sql`.

### 1.4. Endpoints existentes

Prefijos sin `/api`. IDs de rutas son UUID salvo CIP. La identidad actual se obtiene de `X-User-Id`; alta requiere además `X-User-Email` y `X-User-Full-Name`. Las cabeceras se consultan según la operación. Administración usa `X-Admin-Token`; el cambio de estado administrativo usa además ID del actor y `X-Account-Owner-Email`. No existe validación JWT implementada en Account.

| Método y ruta | Entrada principal | Salida de éxito |
| --- | --- | --- |
| `POST /accounts` | Sin body; identidad de cabeceras | 201, `AccountResponse` y `Location: /accounts/{id}` |
| `PATCH /accounts/{accountId}/status` | `UpdateAccountStatusRequest(status, reason)` | 200, `StatusChangeResponse(message)` |
| `GET /accounts/{accountId}/status-history` | Cuenta propia | 200, lista de `AccountStatusHistoryResponse`, fecha descendente |
| `POST /products` | `CreateProductRequest(type, alias)` | 201, `ProductResponse` y Location |
| `GET /products` | Usuario actual | 200, lista de productos propios |
| `GET /products/{productId}` | Producto propio | 200, `ProductResponse` |
| `GET /products/destinations/{cip}` | CIP de producto y cuenta activos | 200, `DestinationProductResponse` |
| `GET /products/destinations/{cip}/qr` | Mismo destinatario | 200, bytes `image/png` |
| `GET /products/{productId}/movements` | Producto propio | 200, lista de `ProductMovementResponse`, fecha descendente |
| `POST /products/valid-product` | `ValidProductRequest(productAccountNumber, amount)` | 200, boolean de suficiencia del saldo; no reserva dinero |
| `PATCH /products/{productId}/alias` | `UpdateProductAliasRequest(alias)` | 200, `ProductResponse` |
| `PATCH /products/{productId}/status` | `UpdateProductStatusRequest(status)` | 200, `ProductResponse` |
| `POST /transfers` | `Idempotency-Key` obligatorio y `TransferRequest` | 200, `TransferResponse(message, operationId)` |
| `GET /admin/users/{userId}/account` | Usuario y credencial administrativa | 200, cuenta con todos sus productos |
| `PATCH /admin/users/{userId}/accounts/{accountId}/status` | Request de estado, credencial, actor y correo del titular | 200, mensaje |
| `POST /admin/products/{productId}/credit` | `CreditProductRequest(amount)` y credencial administrativa | 200, producto con saldo actualizado; abono sandbox |
| `GET /admin/transactions` | `minAmount`, `maxAmount` opcionales, `page`, `size`, `sort`, credencial | 200, `PageResponse<ProductMovementResponse>`; por defecto 20 y `createdAt DESC` |

Contratos de salida, en `application/dto/`:

- `AccountResponse`: ID, userId, estado, productos y fechas de apertura/cierre/creación/actualización.
- `ProductResponse`: ID, tipo, alias, saldo, moneda, estado, CIP. **No expone `cardNumber`**.
- `DestinationProductResponse`: CIP, `destinationAccountNumber` (se obtiene de `cardNumber`) y nombre del titular; sin saldo.
- `ProductMovementResponse`: ID, operationId/type, dirección, importe, balanceAfter, CIP de contraparte, descripción y fecha. No incluye ID del producto en el DTO actual, incluso en consulta global.
- Historial: ID, estado anterior/nuevo, motivo, actor y fecha. Página: content, page, size, totalElements, totalPages.

Validación HTTP: tipo/estado no nulos; alias y motivo no vacíos, hasta 255; transferencias con origen/destino de 16 dígitos y CIP de 20, importe positivo, máximo 15 enteros y 4 decimales. Abono usa el mismo límite numérico. `ValidProductRequest` exige importe mínimo `0.0001`, pero no tiene `@Digits` ni patrón numérico de cuenta: no es una validación idéntica a `TransferRequest`.

`GlobalExceptionHandler` convierte `IllegalArgumentException` en 400, `IllegalStateException` y violaciones de integridad en 409, y conserva el estado de `ResponseStatusException`. Para transferencias, `INVALID_ACCOUNT`/`INVALID_AMOUNT` dan 400 y los demás códigos 409 (`ACCOUNT_BLOCKED`, `INSUFFICIENT_FUNDS`). `ErrorResponse` tiene status, error, message y code. No hay handlers propios para validación MVC, body ilegible o cabeceras faltantes: no asumir que producen ese mismo contrato; intervienen las respuestas estándar del framework.

`AccountStatusHistoryController` y `ProductMovementController` tienen prefijo e inyección, pero ningún método HTTP. No constituyen endpoints operativos. No hay GET `/accounts/{id}` aunque el alta emita esa Location, ni ruta de consulta de cuenta propia equivalente a la consulta administrativa. Es una ausencia observable, no un requisito nuevo confirmado.

Documentación: `OpenApiConfig` configura metadatos y redirecciones `/docs` y `/docs/` a `/scalar`, servido por el starter declarado. No se comprobó su disponibilidad en ejecución.

Evidencia de rutas: `infrastructure/controller/{AccountController,ProductController,TransferController,AdminController,GlobalExceptionHandler}.java`.

### 1.5. Casos de uso y atomicidad

| Operación / clase | Comportamiento actual y límite transaccional |
| --- | --- |
| Alta, `AccountService.createAccount` | `@Transactional`: cuenta activa, historial inicial, evento en outbox y producto SAVINGS inicial con alias fijo. Deben confirmarse o revertirse juntos. La unicidad SQL limita una cuenta por usuario; no hay preconsulta específica de duplicados. |
| Estado de cuenta, `AccountService` | Métodos de propietario/administrador transaccionales: estado, historial y evento juntos. Verifican cuenta–propietario. Para cerrar, bloquea cuenta por usuario y productos por UUID ordenado; rechaza cualquier producto con saldo distinto de cero, incluso inactivo. No cambia automáticamente el estado de cada producto. |
| Alta/estado de producto, `ProductService` | Transaccionales. Bloquean primero la cuenta; cuentan activos para altas/reactivaciones. Cambio de estado bloquea producto y valida propiedad. Alta, conteo y persistencia deben pertenecer a la misma transacción para respetar el límite concurrente. |
| Alias, `ProductService.updateAlias` | Transaccional; propiedad, cuenta activa y validación de alias antes de guardar. |
| Transferencia, `TransferService.transfer(String, TransferRequest)` | Transaccional: reserva idempotente, débito, crédito, dos movimientos, resultado idempotente y evento outbox se confirman juntos. Ninguna publicación Kafka forma parte de este commit. |
| Abono, `TransferService.creditProduct` | Transaccional: bloqueo, UPDATE de crédito y un movimiento `SANDBOX_CREDIT`, sin contraparte. No publica evento de transferencia. |
| Consultas | `readOnly=true` en cuenta por usuario, historial, productos, destinatario/QR, prevalidación y transacciones globales. Historial y movimientos propios verifican pertenencia antes de consultar esos registros. |
| Relay, `AccountOutboxDispatcher.deliver` | Transacción independiente: claim con `FOR UPDATE SKIP LOCKED`, envío Kafka, marcar publicado o registrar reintento. Bloqueo durante el envío, espera hasta 10 segundos. No hay transacción distribuida PostgreSQL–Kafka. |

Detalle de transferencia:

1. Valida clave no vacía, máximo 64, e importe positivo.
2. `JdbcTransferExecutionAdapter.reserveOrFind` inserta con `ON CONFLICT DO NOTHING`. Reutilizar la clave con usuario, origen, destino e importe equivalentes devuelve operación previa; datos distintos generan conflicto. El importe se compara con `BigDecimal.compareTo`, no por escala.
3. Resuelve origen por usuario y número; destino por CIP y número del mismo producto. Rechaza transferir al mismo producto; admite productos diferentes de la misma cuenta.
4. Bloquea los dos productos en orden estable de UUID y vuelve a leer. Exige productos/cuentas activos, moneda PEN y fondos suficientes.
5. UPDATE de débito condicionado por saldo y estados; UPDATE de crédito condicionado por estados. Ambos deben afectar exactamente una fila. Los métodos Spring Data usan `flushAutomatically` y `clearAutomatically`.
6. Registra movimientos `TRANSFER` de igual importe y mismo operationId, direcciones opuestas y saldo posterior releído. Completa la reserva y encola `TRANSFER_COMPLETED`.

La sobrecarga `transfer(TransferRequest)` genera una clave nueva y llama al método anotado dentro del mismo objeto, pero no tiene `@Transactional`. **Riesgo a caracterizar**: una llamada externa a esa sobrecarga no atraviesa el proxy del método interno para iniciar su transacción. La ruta HTTP utiliza la sobrecarga con clave; no atribuir el mismo riesgo a ese camino ni declarar un fallo reproducido.

Evidencia adicional: `infrastructure/persistence/adapter/JdbcTransferExecutionAdapter.java`, `JpaProductRepositoryAdapter.java`, `infrastructure/persistence/repository/SpringDataProductRepository.java`.

### 1.6. Integraciones y configuración

- **PostgreSQL implementado**: JPA para entidades principales y JDBC para idempotencia/outbox. Flyway activo, `ddl-auto=none`. Hikari y timeouts de conexión/SQL/bloqueo configurados. Perfiles `dev` y `docker`; no usarlos como datasource de pruebas.
- **Kafka implementado en código, operación pendiente de verificar**: temas `account.status.changed` y `transfer.events`, dos particiones y una réplica en `KafkaAdminConfig`. Producer usa `KafkaTemplate<String,String>` y toma serializers de `KafkaProperties`; los YAML revisados no declaran serializers explícitos. Conviene comprobar arranque/envío con la configuración efectiva, sin afirmar aquí una falla del broker.
- **Outbox implementado**: el cambio bancario guarda JSON y metadatos en la misma base/transacción. `AccountStatusChangeEvent` usa email como clave y cuenta como correlación; `TransferEventsEvent` usa CIP de origen y operationId. Contratos versión 1 incluyen eventId, tipo, fecha y usuario, además de los datos del hecho.
- **Scheduler implementado**: consulta hasta 25 pendientes cada 2 segundos por defecto; reintento exponencial con variación aleatoria y espera acotada; purga publicados con antigüedad de 30 días cada hora. No hay máximo de intentos ni cola de fallos terminales implementados.
- El diseño permite **duplicados de entrega** si Kafka confirma y el marcado SQL no llega a confirmarse. No hay garantía exactly-once. El consumidor debe acordar tratamiento por eventId; no se revisó ni se presume implementado en otro servicio.
- **User Service parcial**: `ConfigClientUser` crea WebClient y existe propiedad `mcc.user`, pero `UserClient` contiene todo su método comentado. `AccountService` lo inyecta sin invocarlo. No hay consulta efectiva a usuarios ni sincronización de sus estados.
- **Identidad parcial**: `StubCurrentUserAdapter` lee cabeceras, sin verificar firma, permisos ni estado del usuario. Su comentario menciona fallback de usuario configurado que el método real no implementa. Cabecera ausente genera `RuntimeException`; UUID mal formado pasa por `UUID.fromString`.
- **Administración parcial respecto a identidad real**: `AdminAccessGuard` sí compara credencial configurada y rechaza con 403, pero es una credencial compartida, no autorización por principal/permisos. El actor auditado procede del stub.
- **QR implementado**: ZXing produce PNG 300×300 con UTF-8 y contenido `banking-platform:transfer:v1:` seguido de JSON del destinatario. Fallos de escritura/IO se envuelven como `IllegalStateException`.

### 1.7. Funcionalidades parciales y desajustes con evidencia

| Hallazgo | Clasificación / límite comprobable |
| --- | --- |
| Autenticación y consulta de usuarios | Parcial, por stub y cliente comentado. No existe en Account comprobación biométrica ni es posible inferir de aquí su contrato definitivo. |
| Abono de fondos | Implementado como sandbox en `TransferService.creditProduct` y `AdminController`. La ruta no está condicionada a un perfil de pruebas. No existe integración real de ingreso externo. |
| Esquema vs JPA | `V3__add_owner_full_name_to_accounts.sql` agrega nombre nullable; `AccountEntity` lo declara no nulo. `AccountEventOutboxEntity` no declara los defaults SQL de V6 para creación/intentos/próximo intento, pero el INSERT JDBC depende de ellos. `create-drop` no equivale al esquema migrado. |
| Consultas y DTO | `ProductResponse` omite el número requerido como origen por transferencias; destinatario sí lo expone por su ruta. Confirmar la experiencia necesaria antes de cambiar el contrato. Historial/movimientos propios sin paginación; consulta administrativa global sí paginada. |
| Controladores sin métodos y DTO sin flujo HTTP | `AccountStatusHistoryController`, `ProductMovementController` y `CreateProductMovementRequest` no forman una API de creación manual de movimientos. No proponer completarla como si fuera requisito. |
| Concurrencia de estados y saldos | Hay bloqueos para productos y para el cierre de cuenta; cambios de cuenta a INACTIVE/SUSPENDED no siguen ese mismo bloqueo explícito. Se requieren escenarios concurrentes para precisar garantías; no se confirma una carrera reproducida. |
| Códigos únicos de producto | `CodeGenerator` genera dígitos aleatorios y SQL impone unicidad; no hay reintento específico ante colisión. Registrar y probar el comportamiento actual antes de decidir una política nueva. |

JWT, permisos, posibles rutas adicionales, límites de transferencia o cambios del modelo monetario serían trabajos **propuestos**, sujetos a definición de comportamiento. No son funcionalidades implementadas ni requisitos derivados automáticamente del código.

## 2. Estado de las pruebas

### 2.1. Inventario y comportamiento comprobado por su código

Hay **20 clases** de pruebas Java. Rutas de esta sección relativas a `account/src/test/java/com/bup/account/`. Los nombres indican intención; se revisaron configuración y aserciones representativas, sin ejecución ni medición de cobertura.

| Ruta / clase | Nivel actual y comportamiento cubierto |
| --- | --- |
| `domain/model/AccountTest` | Unitario: apertura activa, fecha por defecto, rechazo de reapertura. |
| `domain/model/AccountStatusTest` | Unitario parametrizado: transiciones válidas/inválidas, conjunto de destinos, nulo/mismo estado y fecha de cierre. |
| `domain/model/ProductTest` | Unitario, `@Nested`: apertura/cero/PEN, asignación y longitud de tarjeta/CIP, no sobrescritura, pausa/reactivación/cierre, rechazo de saldo al cerrar. No hay clase dedicada `ProductStatusTest`. |
| `application/service/AccountServiceTest` | Mockito: alta, producto inicial, respuesta/historial/evento, consulta administrativa, transiciones del propietario, pertenencia, suspensión administrativa y cierre con/sin saldo. |
| `application/service/ProductServiceTest` | Mockito: creación y límite tres, cuenta suspendida, productos propios, QR/delegación y destinatario suspendido, detalle/movimientos, alias, reactivación y cierre con saldo. |
| `application/service/TransferServiceTest` | Mockito: llamadas de débito/crédito, bloqueos de productos, movimientos correlacionados, sandbox, importe/origen/destino/mismo producto/fondos y eventos/no publicación ante fallos. No demuestra atomicidad real de DB. |
| `application/service/ProductQrGeneratorServiceTest` | Unitario sin Spring: genera PNG y lo decodifica con ZXing para comprobar el contenido del destinatario. Usa ObjectMapper real. |
| `infrastructure/event/AccountStatusChangeEventTest` | Mockito: verifica encolado del hecho completo en outbox, tema/clave/metadatos/correlación. No envía Kafka. |
| `infrastructure/event/TransferEventsEventTest` | Mockito: encolado de transferencia y correlación por operación. |
| `infrastructure/controller/TransferRejectionContractTest` | Unitario directo de `GlobalExceptionHandler`: código de fondos insuficientes y 409. No recorre HTTP ni serialización MVC. |
| `infrastructure/controller/AccountControllerIT` | Spring completo + MockMvc + PostgreSQL: alta/producto inicial, límite de productos, listado propio, destinatario, detalle, movimientos propios/ajenos y alias. |
| `infrastructure/controller/AccountStatusControllerIT` | Spring completo + DB: auditoría inicial y orden, pausa/reactivación, suspensión administrativa, credencial inválida, propietario sin facultad de cierre/suspensión, cierre con saldo, cuenta cerrada, mismo estado, propiedad e inexistencia. |
| `infrastructure/controller/AccountStatusRollbackIT` | Integración con puerto de historial sustituido para provocar fallo: revierte estado del propietario/administrador. Es inyección de fallos, no flujo con todos los componentes internos reales. |
| `infrastructure/controller/AccountStatusMigrationIT` | Spring + SQL real migrado: admite SUSPENDED en cuenta e historial; crédito/débito no afectan producto de cuenta suspendida. Solo el segundo método es transaccional de test. No usa MockMvc pese al paquete. |
| `infrastructure/controller/AdminAccountDetailsIT` | Spring completo + DB: cuenta/productos de usuario, credenciales ausentes/incorrectas, inexistencia y rechazo de acceso a abono/consulta global. |
| `infrastructure/controller/AdminTransactionsIT` | Spring completo + DB: páginas, tamaño, orden, filtros mínimo/máximo/rango, vacíos, exclusión efectiva y consulta sin escritura; rechazo de métodos distintos de GET. |
| `infrastructure/controller/TransferControllerIT` | Spring completo + DB: monto mínimo en prevalidación, idempotencia secuencial y conflicto por monto distinto, sandbox, transferencias misma/distinta cuenta, dos movimientos/operationId/saldos, fondos insuficientes, inexistencia, origen ajeno y destino discordante. |
| `infrastructure/controller/ProductLifecycleIT` | Spring + migraciones + DB: pausa/reactivación, cierre rechazado con saldo, transferencia para vaciar, cierre irreversible conservando movimientos; dos creaciones concurrentes respetan tres activos. |
| `infrastructure/event/AccountOutboxIT` | Spring + migraciones + DB: falla creación de producto mediante mock interno y revierte cuenta/historial/outbox; dispatcher conserva evento ante fallo Kafka simulado y marca publicado tras reintento. No prueba broker real. |
| `AccountApplicationTests` | Smoke de contexto completo: inicia PostgreSQL manualmente en bloque estático; datasource dinámico y Flyway activo. No es unitario aunque Surefire lo descubre por su nombre. |

### 2.2. Mockito, Spring Test y bases actuales

- Servicios: `@ExtendWith(MockitoExtension.class)`, mocks de puertos, captors y construcción explícita del servicio en `@BeforeEach`; mappers DTO reales vía `Mappers.getMapper`. No levantan Spring ni contenedores. `TransferServiceTest` usa un stub `lenient` de reserva idempotente que normalmente devuelve vacío: el camino de replay requiere pruebas propias.
- Integración: `@SpringBootTest`, `@Testcontainers`, contenedor estático `@Container @ServiceConnection` repetido en nueve clases IT. La conexión la suministra Testcontainers, no la base de desarrollo. `AccountApplicationTests` usa otra estrategia con `postgres.start()` y `@DynamicPropertySource` para URL/usuario/contraseña.
- MockMvc se construye manualmente con `webAppContextSetup` en varias clases, repitiendo cabeceras por defecto. No hay `@WebMvcTest`, `@DataJpaTest` ni una configuración compartida de PostgreSQL.
- Las IT suelen sustituir `KafkaAdmin`, `AccountEventPublisherPort` y `TransferEventPublisherPort`. Algunas también sustituyen `UserClient`; hoy no se invoca. Sustituir publishers internos elimina el outbox del recorrido: esas IT no acreditan atomicidad con eventos.
- `AccountOutboxIT` mantiene adaptadores de eventos/outbox reales, pero sustituye `KafkaTemplate` y `ProductRepositoryPort`; el segundo sirve para provocar un fallo interno deliberado. Es útil, pero debe separarse de flujos completos con internos reales.
- Seis clases desactivan Flyway y fuerzan `ddl-auto=create-drop`: `AccountControllerIT`, `AccountStatusControllerIT`, `AccountStatusRollbackIT`, `AdminAccountDetailsIT`, `AdminTransactionsIT`, `TransferControllerIT`.
- `AccountStatusMigrationIT`, `ProductLifecycleIT`, `AccountOutboxIT` y el smoke conservan la configuración base de migraciones. No hay H2 ni base en memoria declarada.
- No se observa ejecución paralela global configurada. La concurrencia explícita de `ProductLifecycleIT` utiliza executor y latch; las transacciones de los hilos no pueden limpiarse con rollback automático del hilo del test.

### 2.3. Repeticiones y aislamiento

- Imagen PostgreSQL y anotaciones repetidas en IT; estrategia de ciclo de vida distinta en el smoke. Si Spring cachea contextos mientras JUnit detiene contenedores por clase, compartir después puede dejar conexiones a contenedores detenidos: la reutilización debe diseñar ambos ciclos de vida juntos.
- Repiten alta de cuenta, producto, abono, bodies JSON, montaje de MockMvc y cabeceras. Hay parseo de ID mediante `split` sobre JSON en `TransferControllerIT`; conviene usar ObjectMapper al reorganizar.
- Muchas pruebas usan `UUID.randomUUID()` para evitar colisiones sin limpiar todos los datos. No equivale a aislamiento completo: quedan cuentas, productos, reservas y potencialmente outbox entre métodos de una clase.
- `TransferControllerIT` y `AdminTransactionsIT` limpian movimientos con `deleteAllInBatch`, no todas las tablas. `fund()` además elimina el movimiento del abono antes de comprobar transferencias. Esto oculta la relación libro–saldo de la preparación; conviene comprobar el incremento de movimientos por operación conservando el historial de financiación.
- `AccountOutboxIT` hace consultas globales sin filtro para recuperar un solo evento/historial. Sus dos casos actuales no demuestran por sí solos dependencia de orden, pero la estrategia es frágil al añadir casos con filas persistentes.
- Scheduling está activado por la aplicación. Solo `AccountOutboxIT` demora explícitamente la publicación; otros contextos pueden ejecutar tareas de fondo y competir con limpieza o aserciones si generan pendientes reales.
- Existe un comentario obsoleto en `AccountControllerIT` indicando que no hay migraciones: V1–V6 sí existen. Documentación y configuración de prueba deben alinearse con el código actual.

### 2.4. Ausencias prioritarias según comportamiento existente

No se encontró cobertura específica suficiente para los siguientes escenarios; son huecos de pruebas, no fallos reproducidos:

1. **Rollback monetario tardío:** crédito falla después del débito; falla el primer/segundo movimiento, completar la reserva o insertar outbox. Verificar ambos saldos, movimientos, reserva y evento sin cambios parciales. Los casos actuales de fondos insuficientes fallan antes de escribir.
2. **Concurrencia financiera:** dos transferencias compiten por fondos; transferencias cruzadas; misma clave simultánea; cierre de cuenta/producto frente a transferencia/abono; suspensión/pausa de cuenta concurrente. Hay concurrencia de altas, no cobertura equivalente de transferencias.
3. **Idempotencia de persistencia:** replay con importe de escala equivalente; cambios de origen/destino/usuario; reserva revertida y reintento; clave inválida; no duplicar evento en replay. La clave es global actualmente: reutilización por otro usuario debe comprobarse como conflicto según implementación, no cambiarse implícitamente a clave por usuario.
4. **Persistencia aislada:** pruebas propias de adaptadores JPA/JDBC y consultas con PostgreSQL migrado: unicidad/FK/CHECK, defaults outbox, mapeos, timestamps, actualizaciones condicionales y bloqueos con conexiones/transacciones independientes.
5. **Precisión y límites:** `0.0001`, más de cuatro decimales, límite de 15 enteros, acumulación que excede `numeric(19,4)` en destino; nada debe quedar debitado si PostgreSQL rechaza el crédito. La validación del monto individual no garantiza capacidad del saldo acumulado.
6. **HTTP aislado:** matriz de body faltante/malformado, campos nulos/blancos, enums/UUID/patrones inválidos, exceso de longitud/decimales, Idempotency-Key ausente/vacío/largo, Location, serialización y formato de errores. Solo hay un test directo del handler, además de los escenarios de IT.
7. **Unitarios faltantes:** `AccountStatusHistoryService`, `ProductMovementService`, prevalidación `validProduct` y más ramas de transferencias (moneda/estados/replay), límites de alias, matriz completa de `ProductStatus`, `AdminAccessGuard` y stub de identidad. Cubrir riesgos de comportamiento, no getters por sí mismos.
8. **Outbox:** claim concurrente, no reclamar publicado/no vencido, límites/orden de lote, retención, interrupción/timeout, contenido JSON real del evento de transferencia y envío con serialización Kafka efectiva. La librería Kafka de test está disponible, pero no hay prueba de broker real.

### 2.5. Comandos actuales para ejecución posterior

**No ejecutados en esta etapa.** Ejecutar desde `account/`, con JDK 21 y Maven Wrapper. Las IT y el smoke requieren Docker accesible; sus conexiones deben seguir siendo las de Testcontainers, sin activar `dev`/`docker` ni sustituirlas por una URL de desarrollo.

```bash
# Unitarios existentes: dominio, servicios, eventos y handler; excluye el smoke.
./mvnw -Dtest='AccountTest,AccountStatusTest,ProductTest,AccountServiceTest,ProductServiceTest,TransferServiceTest,ProductQrGeneratorServiceTest,AccountStatusChangeEventTest,TransferEventsEventTest,TransferRejectionContractTest' test

# Integración existente (incluye persistencia y flujos mezclados).
./mvnw -Dtest='*IT' test

# Casos actuales que usan las migraciones con aserciones funcionales.
./mvnw -Dtest='AccountStatusMigrationIT,ProductLifecycleIT,AccountOutboxIT' test

# Smoke de arranque con PostgreSQL.
./mvnw -Dtest=AccountApplicationTests test

# Todas las clases actuales, incluyendo IT explícitamente.
./mvnw -Dtest='*Test,*Tests,*IT' test
```

`./mvnw test` descubre por convención `*Test`/`*Tests` y también inicia el contenedor del smoke. No incluye `*IT` por nombre con la configuración actual. `./mvnw verify` tampoco incorpora automáticamente las IT: no existe Failsafe configurado. No se presenta un comando de “HTTP aislado” o “persistencia aislada” actual porque esas suites aún no están separadas. Descargar dependencias puede ser necesario; no presuponer que `-o` funciona en otra máquina.

## 3. Organización propuesta (sin implementar)

### 3.1. Estructura y convención

Conservar el único módulo Maven `account`, la raíz `com.bup.account` y los paquetes que reflejan producción. Separar por responsabilidad y sufijo, sin introducir un módulo Testcontainers ni un árbol paralelo de abstracciones.

```text
account/src/test/java/com/bup/account/
├── domain/model/
│   ├── AccountTest.java
│   ├── AccountStatusTest.java
│   ├── ProductTest.java
│   └── ProductStatusTest.java                  # matriz de estados propuesta
├── application/
│   ├── service/
│   │   ├── AccountServiceTest.java
│   │   ├── ProductServiceTest.java
│   │   ├── TransferServiceTest.java
│   │   ├── AccountStatusHistoryServiceTest.java
│   │   ├── ProductMovementServiceTest.java
│   │   └── ProductQrGeneratorServiceTest.java
│   └── exception/
│       └── TransferRejectionExceptionTest.java # solo si agrega contrato propio útil
├── infrastructure/
│   ├── persistence/
│   │   ├── adapter/
│   │   │   ├── JpaAccountRepositoryIT.java
│   │   │   ├── JpaProductRepositoryIT.java
│   │   │   ├── JpaProductMovementRepositoryIT.java
│   │   │   ├── JpaAccountStatusHistoryRepositoryIT.java
│   │   │   └── JdbcTransferExecutionIT.java
│   │   └── migration/
│   │       └── AccountSchemaMigrationIT.java
│   ├── controller/
│   │   ├── AccountControllerWebTest.java
│   │   ├── ProductControllerWebTest.java
│   │   ├── TransferControllerWebTest.java
│   │   ├── AdminControllerWebTest.java
│   │   └── GlobalExceptionHandlerTest.java
│   ├── security/
│   │   ├── AdminAccessGuardTest.java
│   │   └── StubCurrentUserAdapterTest.java      # mientras exista el stub
│   └── event/
│       ├── AccountStatusChangeEventTest.java
│       ├── TransferEventsEventTest.java
│       ├── AccountOutboxDispatcherTest.java
│       ├── AccountOutboxSchedulerTest.java
│       ├── AccountOutboxPersistenceIT.java
│       └── AccountKafkaDeliveryIT.java         # contrato externo, si se incorpora
├── flow/
│   ├── AccountOpeningFlowIT.java
│   ├── AccountStatusFlowIT.java
│   ├── ProductLifecycleFlowIT.java
│   ├── TransferFlowIT.java
│   ├── TransferConcurrencyFlowIT.java
│   ├── AdminTransactionsFlowIT.java
│   ├── AccountOutboxFlowIT.java
│   └── AccountFailureInjectionIT.java
├── config/
│   └── PostgreSqlTestConfiguration.java
└── support/
    ├── data/
    │   ├── AccountTestData.java
    │   ├── ProductTestData.java
    │   ├── TransferTestData.java
    │   └── MovementTestData.java
    └── database/
        └── DatabaseCleaner.java                # reutilización concreta en IT/flow
```

La lista es un mapa de destinos, no una orden de crear clases vacías. Mantener nombres de métodos descriptivos como los actuales. `*Test` unitario; `*WebTest` HTTP aislado; `*IT` persistencia/contrato externo; `*FlowIT` flujo completo. `AccountFailureInjectionIT` identifica expresamente pruebas con dobles internos para provocar fallos.

Redistribución sugerida:

- Conservar unitarios de dominio/servicios/eventos; renombrar/mover el test directo del handler al destino del handler, sin llamarlo prueba HTTP.
- Mover la intención de `AccountStatusMigrationIT` a `persistence/migration`; separar el caso de UPDATE condicional en la suite de producto.
- Repartir `AccountControllerIT`, `AccountStatusControllerIT`, `TransferControllerIT` y consultas administrativas en pruebas web de contrato y un conjunto menor de flujos reales. Conservar aserciones de estado bancario en flow, no duplicarlas todas en web.
- `ProductLifecycleIT` aporta escenarios a lifecycle y concurrencia; el rollback con mocks internos queda explícitamente separado. Dividir `AccountOutboxIT` entre flujo real de evento/reintento e inyección de fallo.
- Convertir el smoke en una prueba de arranque del grupo flow, o conservarlo solo si comprueba una configuración no cubierta por otros flujos. No dejar un contenedor oculto en la selección de unitarios.

### 3.2. PostgreSQL compartido en un archivo específico

**Propuesta:** `config/PostgreSqlTestConfiguration.java`, anotado como configuración de test, define un único bean `PostgreSQLContainer<?>` con imagen `postgres:16-alpine` y `@ServiceConnection`. Spring administra inicio/cierre del bean junto al contexto. Cada suite que necesite DB lo importa; se elimina la copia del contenedor y de sus credenciales dinámicas por clase cuando se implemente esta propuesta.

“Compartido” significa definición reutilizable y ciclo de vida ligado al contexto: no prometer un único proceso PostgreSQL para todos los contextos diferentes. Los tests con el mismo contexto pueden aprovechar el caché de Spring; las diferencias de mocks/configuración pueden crear contextos y contenedores distintos. No combinar en esas suites el bean administrado por Spring con `@Container`/parada por clase ni `.start()` estático. No habilitar reutilización persistente entre ejecuciones por defecto.

Mantener en futura configuración de test (por ejemplo `src/test/resources/application-test.yml`, sin credenciales copiadas) Flyway activo y `ddl-auto=validate` para las suites de esquema real; el contenedor aporta la conexión. Añadir una comprobación explícita de datasource de contenedor en la primera prueba de infraestructura, para evitar regresiones a desarrollo. No usar H2 ni `create-drop` como sustituto de las migraciones al acreditar el esquema real.

Para persistencia JPA: slice `@DataJpaTest` con PostgreSQL importado, reemplazo de datasource desactivado, adaptadores/mappers concretos importados cuando sean objeto de la prueba. Para JDBC/outbox: contexto limitado con datasource, transacciones, Flyway, ObjectMapper y componentes necesarios; no levantar controladores para probar SQL. No introducir una clase base genérica para resolver imports que solo comparta una clase.

### 3.3. Reglas por nivel

| Nivel | Componentes reales | Dobles / infraestructura |
| --- | --- | --- |
| Dominio | Modelos y estados | JUnit/AssertJ, sin Spring/DB; Mockito solo si existe colaboración real que lo justifique |
| Servicios | Servicio bajo prueba y mappers sencillos reales | Mockito para puertos; sin contenedores; verificar resultados y ausencia de efectos en rechazos |
| Persistencia | Repositorios/adaptadores, mappers, JDBC y transacciones | PostgreSQL Testcontainers y migraciones; no mockear el repositorio cuyo SQL se verifica |
| HTTP | MVC, controller, validación, conversión, ObjectMapper y advice | `@WebMvcTest` con casos de uso sustituidos; sin DB. Incluir guardia real con configuración ficticia cuando se compruebe acceso; no simularla siempre |
| Flujos | Contexto Spring, puertos/adaptadores internos, repositorios, outbox y DB | Solo integraciones externas necesarias: por ejemplo KafkaTemplate simulado para aislar el broker; no sustituir publishers internos ni persistencia |
| Fallos internos controlados | Transacciones y DB reales | Suite explícita y acotada con un doble/spy interno para provocar un fallo que no sea viable producir por restricciones reales; no presentarla como flujo completo |

Las futuras importaciones de slices deben corresponder a Spring Boot 4; no copiar paquetes de ejemplos de Boot 3 sin verificarlos al implementar. No hace falta cambiar dependencias para escribir la mayoría de estas pruebas: las herramientas ya están declaradas.

En flujos de negocio, mantener reales `AccountStatusChangeEvent`, `TransferEventsEvent`, `JdbcAccountEventOutbox` y `JdbcTransferExecutionAdapter`. Para verificar el enlace Kafka real, usar una prueba de contrato separada con broker de test; elegir/configurar esa infraestructura será un cambio posterior, no una capacidad que ya exista.

### 3.4. Limpieza, scheduling y concurrencia

- Unitarios: instancia nueva del servicio y datos nuevos por método; evitar `lenient()` global si un stub solo hace falta en algunos casos.
- Persistencia de una transacción: rollback por método; usar `flush` y limpiar contexto de persistencia cuando se quiera comprobar lo escrito en DB, no solo el objeto en memoria. No ocultar restricciones diferidas detrás de un rollback sin flush.
- HTTP con mocks: reinicio de mocks y contexto de request por prueba, sin persistencia compartida.
- Flujos con commits reales: `DatabaseCleaner` concreto antes de cada prueba, fuera de la transacción del escenario, limpia las seis tablas de aplicación (`account_event_outbox`, `transfer_execution`, `account_movements`, `account_status_history`, `products`, `accounts`) en la DB de contenedor; preservar `flyway_schema_history`. No borrar esquema ni relanzar migraciones para cada método.
- No depender únicamente de `@Transactional` en el test para limpiar solicitudes en servidor real, tareas asíncronas o hilos concurrentes. En esos casos la operación debe confirmar y observarse desde una transacción independiente.
- Evitar ejecución paralela de métodos que comparten esquema/limpieza. Las pruebas de concurrencia controlan sus propios hilos, esperan su terminación y usan transacciones/conexiones separadas, latches y tiempos máximos; no sleeps como mecanismo de sincronización.
- Scheduling: en contextos flow sustituir únicamente el disparo automático por invocación manual del scheduler/dispatcher o controlar sus triggers con configuración de test específica. Eliminar esperas temporales como garantía de aislamiento. Mantener reales las operaciones de outbox; ninguna tarea debe ejecutarse mientras se limpian tablas.
- Aserciones por operationId/eventId/productId; para invariantes globales, comenzar con DB limpia. Mantener movimientos de financiación y comparar deltas/contenido de la operación probada, en lugar de borrar parte del libro durante el escenario.
- Pruebas de retención/reintento: fijar explícitamente fechas en filas de preparación y comprobar rangos o vencimiento. No exigir un valor exacto al jitter aleatorio actual.

### 3.5. Data Providers / fábricas concretas

Proponer métodos estáticos pequeños en `support/data`; cada llamada devuelve **nuevo objeto, builder y grafo mutable asociado**. Solo constantes inmutables compartidas (UUID, String, BigDecimal, fecha). Sin repositorios, Spring, contenedores ni acceso implícito a la DB.

| Proveedor | Métodos de ejemplo propuestos | Reutilización concreta |
| --- | --- | --- |
| `AccountTestData` | `activeAccount(UUID accountId, UUID userId)`, `activeEntity(UUID accountId, UUID userId)` | Propiedad, estados, persistencia y servicios |
| `ProductTestData` | `activeProduct(Account account, UUID productId, String cip, String number, BigDecimal balance)`, `createRequest(ProductType type, String alias)`, `activeEntity(AccountEntity owner, ...)` | Origen/destino, límite activos, cierres y SQL |
| `TransferTestData` | `request(String source, String destinationCip, String destinationNumber, BigDecimal amount)`, `creditRequest(BigDecimal amount)` | Validación, transferencias, replay y sandbox |
| `MovementTestData` | `credit(Product product, UUID operationId, BigDecimal amount, BigDecimal balanceAfter)` y equivalente de entidad cuando se repita | Consultas/paginación/mapeo; no fabricar efectos financieros automáticamente |

Datos legibles y deterministas: IDs explícitos distintos para titular/otro usuario/producto origen/destino; números ficticios de 16 dígitos, CIP ficticios de 20, moneda PEN, importes como `new BigDecimal("100.0000")`, `"30.0000"` y `"0.0001"`. No copiar identidades ni credenciales reales. Parámetros del caso deben mostrar exactamente lo que cambia.

Una fábrica que recibe una cuenta usa esa asociación de forma explícita; si dos escenarios requieren independencia, se crea una cuenta nueva por llamada o se copia el grafo. No guardar una cuenta/producto mutable en un campo estático ni devolver un singleton. Los builders con `now()` deben sobrescribirse con fechas explícitas cuando el orden/fecha sea objeto de prueba. UUID aleatorio no sustituye limpieza; en tests del generador de códigos sí se comprueban sus propiedades, no una secuencia numérica fija.

Evitar una fábrica universal con veinte parámetros/flags o un proveedor que abra cuentas por HTTP y persista entidades a la vez. Mantener helpers locales si solo los usa una clase. Añadir proveedor de historial/eventos o helper HTTP compartido únicamente al aparecer duplicación concreta adicional. No introducir clases base o interfaces de test sin consumidores y responsabilidad claros.

### 3.6. Ejecución propuesta, aún no disponible como suites separadas

Mantener Surefire con selección explícita es suficiente inicialmente; no requiere un módulo adicional ni agregar Failsafe en esta etapa. Con los nombres propuestos y el smoke reclasificado, estos comandos seleccionarían los niveles:

```bash
# Unitarios: excluye *WebTest y cualquier *IT.
./mvnw -Dtest='*Test,!*WebTest' test

# HTTP aislado, sin contenedores.
./mvnw -Dtest='*WebTest' test

# Persistencia y esquema real.
./mvnw -Dtest='*RepositoryIT,*ExecutionIT,*MigrationIT,*OutboxPersistenceIT' test

# Flujos completos con componentes internos reales.
./mvnw -Dtest='*FlowIT' test

# Inyección de fallos internos, grupo explícito.
./mvnw -Dtest=AccountFailureInjectionIT test

# Contrato Kafka si se incorpora.
./mvnw -Dtest=AccountKafkaDeliveryIT test

# Conjunto completo, incluidos grupos IT.
./mvnw -Dtest='*Test,*IT' test
```

Estos comandos son una **propuesta posterior**: no usarlos para concluir cobertura mientras los archivos sigan con la organización actual. Si se decide automatizar fases `test`/`verify` con Surefire/Failsafe, hacerlo como cambio independiente y comprobar descubrimiento explícito para evitar IT omitidas o ejecutadas dos veces.

## 4. Plan de implementación posterior con TDD

### 4.1. Disciplina de trabajo

Por cada comportamiento nuevo o defecto confirmado: (1) definir entrada, resultado e invariantes; (2) escribir una prueba que falle por ese comportamiento ausente; (3) implementar el cambio mínimo; (4) refactorizar manteniendo pruebas correctas; (5) añadir integración/flujo si la garantía depende de SQL, proxy transaccional, HTTP o concurrencia.

Una prueba no se considera roja por un broker externo caído, un datasource incorrecto o una fixture rota: corregir primero la infraestructura. Para código que ya cumple la regla, añadir prueba de caracterización que pase y documentarlo; no romperlo artificialmente para afirmar TDD. Ningún refactor de carpetas/fábricas debe cambiar expectativas funcionales para conseguir un resultado verde.

### 4.2. Orden por funcionalidad y riesgo

| Prioridad | Comportamiento a fijar y prueba inicial | Cambio mínimo posterior / integración necesaria |
| --- | --- | --- |
| P0 — base de verificación | Selección de unitarios sin Docker; datasource de contenedor; esquema V1–V6 real; limpieza entre casos. Caracterizar primero los tests existentes. | Extraer configuración PostgreSQL, acordar lifecycle/cleaner y reclasificar smoke. Ejecutar y registrar resultados solo en la etapa autorizada; no tocar producción para ocultar diferencias de esquema. |
| P1 — transferencia atómica | Dados saldos 100 y 50, transferir 30 produce 70 y 80, dos movimientos correlacionados, reserva completa y un evento. Ante fallo tras débito o al escribir movimientos/outbox, ningún efecto parcial. | Ampliar unitarios de ramas; integración con restricciones/fallos controlados y comprobación postrollback desde otra transacción. Si aparece defecto real, prueba roja específica y corrección mínima de la frontera transaccional. Caracterizar por separado la sobrecarga sin clave. |
| P1 — idempotencia | Misma clave y mismos datos, incluso importe de escala equivalente, conserva operación/saldos y no duplica movimientos/evento; datos distintos se rechazan. Dos solicitudes simultáneas ejecutan una sola operación. | Pruebas de `JdbcTransferExecutionAdapter` con PostgreSQL y flujo concurrente. Mantener semántica global actual; no cambiar su alcance ni retención sin acuerdo. |
| P1 — concurrencia y estados | Dos débitos no gastan más que el saldo disponible; cierre y transferencia/abono no dejan una cuenta/producto cerrado con fondos; reactivación/creación concurrente respeta tres activos. | Conexiones e hilos independientes y aserciones de saldos/libro/estados. Definir primero resultado admisible cuando suspensión y transferencia coincidan; si falla una garantía acordada, ajustar solo el bloqueo/validación necesario. |
| P1 — límites monetarios | Montos inválidos se rechazan; monto mínimo válido se aplica; overflow de saldo destino revierte origen, movimientos, reserva y evento. | Unitarios para reglas y web para `@Digits`; integración PostgreSQL para precisión/overflow. No introducir redondeo silencioso ni nuevos límites de producto sin definirlos. |
| P2 — apertura y auditoría | Alta confirma cuenta, producto inicial, historial y outbox juntos; duplicado del usuario no deja restos; cambio de estado conserva actor/motivo/estado anterior. | Aprovechar la cobertura existente; completar flujo real de éxito y fallos con todos los internos reales donde sea posible, y aislar las inyecciones de fallo. |
| P2 — outbox y entrega | Evento solo pendiente después de commit; broker caído no pierde evento; reintento conserva eventId; claims concurrentes no entregan la misma fila simultáneamente; retención solo elimina publicados antiguos. | Unitarios de dispatcher/scheduler, persistencia de claim/defaults/retención y contrato Kafka separado. Si se acuerda soporte de duplicados en consumidor, validarlo fuera del alcance interno de Account. |
| P2 — HTTP, propiedad y consultas | Rechazos antes de invocar caso de uso ante requests inválidos; contratos JSON/errores estables; usuario ajeno no accede a producto/historial; consultas paginadas y ordenadas no escriben. | Slices MVC sin contenedores y unitarios de servicios de lectura; conservar algunos flujos representativos. Cambiar errores/rutas/DTO solo con comportamiento esperado explícito. |
| P3 — autenticación e integración de usuarios | Primero acordar contrato JWT/permisos y origen confiable del nombre/correo; definir respuestas para token ausente/inválido o principal sin permiso. | Pruebas rojas de seguridad cuando se autorice esa funcionalidad; sustitución mínima del stub y adaptación de flujos. No implementar ni asumir ese contrato a partir de comentarios de `UserClient`. |

### Primeros cambios recomendados, en orden

1. Separar la selección de pruebas y extraer `PostgreSqlTestConfiguration`, con migraciones y limpieza fiables; mantener intacto el comportamiento actual.
2. Añadir pruebas de rollback tardío de transferencias y de idempotencia, comprobando también reserva y outbox.
3. Cubrir concurrencia financiera, cierres y límites de precisión sobre PostgreSQL real.
4. Separar contratos HTTP de flujos completos y conservar los componentes internos reales en estos últimos.
5. Extraer fábricas pequeñas de datos donde ya hay repetición; después abordar los defectos o integraciones confirmados con TDD.
