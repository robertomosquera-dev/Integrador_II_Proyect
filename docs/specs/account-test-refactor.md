# Especificación: reorganización de pruebas de Account

## Alcance y contratos

Solo pruebas, configuración de ejecución Maven y esta especificación. Mantener Java 21,
Spring Boot 4.1.1, dependencias y versiones actuales. No cambiar fuentes, contratos,
entidades ni migraciones de producción; no integrar User Service, seguridad o broker Kafka.

Conservar las expectativas existentes: requests/respuestas y 400/403/409, apertura con
SAVINGS inicial, pertenencia, alias, transiciones/auditoría, tres productos activos,
transferencias y sus saldos/movimientos/idempotencia, y atomicidad del outbox.
La línea base ejecutará las 20 clases existentes explícitamente antes de modificarlas.
Registrar fallos funcionales por separado de infraestructura/configuración.

## Destinos de clases actuales

| Actual | Destino |
| --- | --- |
| AccountTest, AccountStatusTest, ProductTest | `domain/model`, unitarias sin Spring |
| AccountServiceTest, ProductServiceTest, TransferServiceTest, ProductQrGeneratorServiceTest | `application/service`, Mockito sin Spring |
| AccountStatusChangeEventTest, TransferEventsEventTest | `infrastructure/event`, unitarias |
| TransferRejectionContractTest | `infrastructure/controller/GlobalExceptionHandlerTest` |
| AccountControllerIT | `flow/AccountOpeningFlowIT` (incluye propiedad/alias existentes) |
| AccountStatusControllerIT | `flow/AccountStatusFlowIT` |
| AdminAccountDetailsIT, AdminTransactionsIT | `flow`, sufijo FlowIT |
| TransferControllerIT, ProductLifecycleIT | `flow`, sufijo FlowIT |
| AccountStatusRollbackIT | `flow/AccountStatusFailureInjectionIT`, fallo interno explícito |
| AccountStatusMigrationIT | `infrastructure/persistence/AccountStatusMigrationIT` |
| AccountOutboxIT | separar fallo de alta en `flow/AccountOpeningFailureInjectionIT` y reintento en `infrastructure/event/AccountOutboxIT` |
| AccountApplicationTests | `flow/AccountApplicationIT` |

Añadir slices `@WebMvcTest` de los cuatro controladores operativos: validación, rutas,
serialización y errores con casos de uso simulados, sin repetir todos los flujos bancarios.
Los flujos conservan servicios, repositorios, idempotencia y publishers/outbox reales;
solo KafkaAdmin/KafkaTemplate se sustituyen en el límite externo. Las suites de inyección
de fallos se identifican expresamente y no se presentan como flujos completos.

## Infraestructura y datos

- `config/PostgreSqlTestConfiguration`: `@TestConfiguration`, bean PostgreSQL
  `postgres:16-alpine` y `@ServiceConnection`, ciclo de vida administrado por Spring.
  Sin `@Container`, arranque estático ni credenciales de desarrollo.
- `config/AccountIntegrationTest` agrupa las anotaciones repetidas por las once IT;
  es una anotación concreta reutilizada, sin jerarquía de clases base. Centraliza
  Flyway/validación y los únicos dobles externos (KafkaAdmin y KafkaTemplate).
- Flyway V1–V6 activo y `ddl-auto=validate` para integración. Nunca alterar el esquema
  para esconder diferencias JPA/migraciones. Registrar y probar los problemas detectados.
- Configuración de test compartida para suspender exclusivamente los triggers de
  scheduling; dispatcher/outbox reales e invocación explícita cuando se prueben.
- `support/database/DatabaseCleaner`: limpiar seis tablas de aplicación, conservar
  `flyway_schema_history`, comprobar URL contra el contenedor antes de limpiar.
  Flujos limpian antes de cada método; persistencia de transacción única usa rollback.
- Mantener movimientos de financiación; seleccionar movimientos por operationId o
  comprobar incrementos, sin borrar el libro en mitad del escenario.
- `support/data/AccountTestData`, `ProductTestData`, `TransferTestData`: extraer solo
  builders/requests realmente repetidos; valores ficticios explícitos, objetos nuevos
  por llamada, sin estado mutable estático, DB ni HTTP. Helpers de una sola clase
  permanecen locales. Añadir caracterización de independencia de las fábricas.

## Secuencia y aceptación

1. Ejecutar línea base sin cambios; conservar resultados en esta especificación.
2. Añadir caracterizaciones que protejan contratos antes de sustituir infraestructura.
3. Refactorizar dominio/servicios/datos y ejecutar ese grupo.
4. Centralizar PostgreSQL, migraciones, limpieza y scheduling; mover IT y ejecutar grupos.
5. Incorporar HTTP aislado y configurar Surefire/Failsafe sin doble descubrimiento.
6. Ejecutar `test` y `verify`; comparar con línea base y revisar diff de producción.

Criterios de aceptación:

- A1: ningún cambio en `account/src/main`, versiones ni dependencias.
- A2: `./mvnw test` descubre unitarias y WebTest, sin Docker ni IT.
- A3: `./mvnw verify` descubre también todas las IT una sola vez mediante Failsafe.
- A4: todas las IT usan PostgreSQL compartido, migraciones reales y validación JPA.
- A5: limpieza protegida, sin base de desarrollo, sin carreras de scheduler ni eliminación
  de movimientos de financiación durante escenarios.
- A6: conservar escenarios/aserciones funcionales actuales; outbox interno real en flujos.
- A7: fábricas reutilizadas y objetos independientes; sin utilidades vacías/genéricas.
- A8: resultados, fallos previos, bloqueos y defectos pendientes registrados sin ocultarlos.

Comandos desde `account/` (los logs de diagnóstico van a `/tmp`):

```sh
# Línea base, antes de migrar nombres/configuración:
./mvnw -Dtest='*Test,*Tests,*IT' test
# Después de cada grupo:
./mvnw -Dtest='AccountTest,AccountStatusTest,ProductTest,AccountServiceTest,ProductServiceTest,TransferServiceTest,ProductQrGeneratorServiceTest' test
./mvnw -Dtest='*WebTest' test
./mvnw -Dtest='*IT' test
# Aceptación:
./mvnw test
./mvnw verify
```

## Resultados

### Línea base antes de reorganizar

- `./mvnw -Dtest='*Test,*Tests,*IT' test`: 163 pruebas, 0 fallos, 0 errores,
  0 omitidas; BUILD SUCCESS (log `/tmp/account-baseline-unrestricted.log`).
- El primer intento en sandbox falló por instrumentación/autoattach de Mockito;
  se repitió fuera del sandbox. No fue un defecto funcional.
- Aunque pasó, la ejecución emitió errores de scheduling/conexión y de cierre de
  Hibernate a contenedores ya detenidos; Surefire forzó la terminación del fork
  después de 30 segundos de cierre. Son problemas de lifecycle de test previos.
- Los cuatro WebTest nuevos caracterizan rutas/validaciones/serialización antes
  de migrar infraestructura: 29 pruebas correctas, log
  `/tmp/account-web-characterization.log`.

### Verificación final

| Comprobación ejecutada | Resultado |
| --- | --- |
| Caracterización de fábricas, `-Dtest=TestDataTest` antes de crearlas | Rojo por símbolos ausentes; no se rompió código existente (`/tmp/account-providers-red.log`) |
| Dominio, servicios, fábricas y WebTest tras extracción | 131 pruebas correctas (`/tmp/account-unit-web-group.log`) |
| Grupo migrado, `clean -Dtest='*FlowIT,*FailureInjectionIT,AccountStatusMigrationIT,AccountOutboxIT,AccountApplicationIT' test` | 61 pruebas correctas antes de añadir la caracterización de limpieza (`/tmp/account-integration-group.log`) |
| `./mvnw test` | 136 correctas; no inició Docker ni ejecutó IT (`/tmp/account-test-final.log`) |
| `./mvnw verify` | 136 en Surefire + 62 en Failsafe, todas correctas (`/tmp/account-verify-final.log`) |
| `./mvnw clean verify` | Mismos 198 casos, 0 fallos, 0 errores, 0 omitidos (`/tmp/account-clean-verify.log`) |
| Auditoría de reportes XML tras `clean verify` | Las 27 clases con pruebas están descubiertas: 16 en Surefire y 11 en Failsafe; intersección vacía, ninguna clase omitida ni inesperada |
| Diff de producción y whitespace | `git diff --exit-code -- account/src/main` y `git diff --check` correctos |

La ejecución inicial del grupo compartido se usó como prueba preliminar de conexión;
los resultados definitivos se tomaron desde `clean` para excluir clases/reportes
residuales de los movimientos. Failsafe conserva la versión 3.5.6 administrada por
el parent existente; no se añadieron dependencias ni versiones explícitas nuevas.

| Criterio | Estado | Evidencia |
| --- | --- | --- |
| A1 | Cumplido | Sin diff en producción; único cambio POM: ejecución de Failsafe, con versión heredada |
| A2 | Cumplido | 136 casos en `test`; sin arranque de contenedores ni clases IT |
| A3 | Cumplido | `clean verify`: 16 clases Surefire + 11 Failsafe, sin intersección y 198 casos |
| A4 | Cumplido | Once IT con `AccountIntegrationTest`; una sola definición del contenedor; V1–V6 y `ddl-auto=validate` |
| A5 | Cumplido | Guardia de URL probada sin DB; limpieza de commits preserva Flyway; persistencia usa rollback; smoke verifica ausencia del procesador de scheduling y presencia del scheduler real |
| A6 | Cumplido | Todos los métodos de escenario originales conservados y ejecutados; publishers/outbox reales en flujos; doble interno solo en clases FailureInjectionIT |
| A7 | Cumplido | Tres fábricas reutilizadas en servicios/HTTP/flow; dos pruebas de independencia y determinismo |
| A8 | Cumplido | Línea base, resultados y diferencia de esquema registrados aquí; ningún fallo de aceptación ni comprobación bloqueada al finalizar |

La selección de movimientos ahora utiliza operationId y conserva el abono de preparación.
La aserción de suma del origen en `registra_los_dos_movimientos` pasa de -40 (libro
recortado artificialmente) a 60 (abono 100 menos transferencia 40). Se conserva la
comprobación de dos patas de la transferencia y se verifica también que el libro
completo coincide con el saldo materializado. No cambia la expectativa financiera.
La prueba de replay comprueba además la reserva y un solo evento de transferencia;
el alta comprueba historial y evento persistidos.

### Diferencias de producción pendientes, sin corregir en esta tarea

`AccountEntity.ownerFullName` declara `nullable=false`, mientras que V3 agrega
`owner_full_name` nullable. La prueba
`AccountStatusMigrationIT.owner_name_migration_is_nullable_although_jpa_declares_it_required`
demuestra ambas condiciones con el esquema migrado real. Es caracterización del
desajuste previo, no aprobación de una nueva regla: queda pendiente acordar su
corrección de producción. Hibernate `validate` pasa porque no verifica esa nulabilidad.
No se modificó JPA ni SQL para esconderlo.

El outbox de los flujos utiliza los defaults reales de V6; se eliminó la dependencia
de esquemas `create-drop`. Ya no se observaron errores de conexión a contenedores
detenidos ni terminación forzada del fork en la verificación limpia. Mockito sigue
utilizando autoattach de la versión instalada: las ejecuciones se realizaron fuera
del sandbox, donde la instrumentación está permitida. No queda un bloqueo de Docker.
