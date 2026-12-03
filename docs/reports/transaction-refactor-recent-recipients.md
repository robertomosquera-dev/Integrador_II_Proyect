# Transaction: capas y destinatarios recientes

El paquete raíz sigue siendo `com.integrador.transaction`. `TransferController` valida, resuelve el sub mediante `TransferPrincipal` y solo invoca `TransferService`. Este coordina consultas, reintentos, Account y el mapeo público. `TransferTransactionService` confirma reserva/outbox, prepara reintentos y confirma resultado/outbox mediante llamadas entre beans con `@Transactional`. Los repositorios Spring Data consultan y bloquean; `TransferReservationRepository` conserva el INSERT ON CONFLICT. Entidades, DTO, mapper, cliente HTTP, excepciones, seguridad y configuración global de OpenAPI tienen sus paquetes correspondientes.

Se conserva la complejidad necesaria: clave única por propietario, comparación numérica del importe, clave estable UUID hacia Account, estados finales irreversibles, contador de intentos sin resolver y recuperación después de éxito remoto con rollback local. Ninguna transacción local abarca HTTP. Currency y description permanecen en Transaction. El DTO real `Account.TransferRequest` recibe **productAccountNumber**, no accountNumber; se conserva ese nombre HTTP sin modificar Account.

El nuevo `GET /transfers/recipients/recent?limit=10` requiere `principal_type=user` y `users.read`, con rango 1..20 (400 fuera del rango). Devuelve 200 y lista de `destinationCip`, `destinationAccountNumber`, `ownerFullName`, `lastTransferAt`, `available`; sin historial devuelve `[]`. La proyección PostgreSQL filtra propietario/COMPLETED, agrupa por CIP/cuenta, calcula MAX(completed_at), ordena fecha descendente y ambos identificadores ascendentes, y aplica LIMIT. Cada destino seleccionado se consulta una vez en Account con Bearer; solo datos coincidentes permiten nombre y available=true. Fallos remotos o discrepancias mantienen identificadores históricos y nombre null. Los errores locales se propagan.

CDD/SDD: la especificación transaction-v1 se actualizó antes de producción contrastando los contratos reales. TDD: se ejecutó la caracterización antes de refactorizar; las pruebas de recientes se escribieron antes de la implementación y su primera ejecución falló en compilación por los tipos aún inexistentes. Se corrigió también un error de preparación de mocks detectado al ejecutarlas. Las pruebas finales cubren enriquecimiento, ausencia, timeout, discrepancia, una consulta por destino, nombres iguales sin fusión, filtro/agrupación/MAX/orden/límite en PostgreSQL y campos/rango/autorización/headers falsificados en MVC.

Comandos ejecutados con JDK 25 (`JAVA_HOME=/home/robert/.sdkman/candidates/java/25.0.4-amzn`, su bin al inicio de PATH) y Docker disponible. Se usó Maven offline con dependencias existentes; en los comandos finales `MAVEN_ARGS=-o`:

| Comando | Resultado real |
|---|---|
| `cd Transaction && ./mvnw -o verify` antes de cambios | 9 Surefire + 12 Failsafe, sin fallos ni omisiones |
| `./mvnw -o verify` tras refactorizar | 7 Surefire + 15 Failsafe, sin fallos ni omisiones |
| `./mvnw -o test` con pruebas nuevas antes de implementar | Rojo: tipos DestinationProduct/RecentRecipientProjection inexistentes |
| `./mvnw -o verify` con recientes | 16 Surefire + 24 Failsafe, sin fallos ni omisiones |
| `cd Transaction && ./mvnw clean verify` (una ejecución final) | 16 unitarias + 24 integraciones, cero fallos, errores u omisiones |
| `./scripts/account-e2e.sh transaction` | 1 recorrido aprobado, cero fallos/errores/omisiones: transferencia 201, recientes verificados y replay 200 sin duplicación; saldos y ledger existentes comprobados |

Surefire solo ejecuta `*Test` (sin Docker); Failsafe ejecuta `*IT`, incluido MVC, sin duplicación. PostgreSQL 16 se configura centralmente en config; Flyway migra y Hibernate valida. La limpieza compartida solo trunca tablas de aplicación. Providers crean objetos nuevos y no persisten ni hacen HTTP. La preparación persistente vive en la integración. No se añadió Redis ni otra infraestructura.

El recorrido existente usa Gateway, Account y Transaction reales, dos PostgreSQL aislados y JWT firmados de prueba. Se amplió únicamente su test para consultar recientes, contrastar nombre/cuenta con Account y verificar que el replay mantiene un solo resultado. No se cambió Gateway ni se ejecutó su suite independiente. Se preservó fuera de los commits el cambio previo del usuario en AccountService.java; no se modificaron reglas financieras, User Service ni Kafka.

Limitaciones conservadas: enriquecimiento secuencial con los timeouts finitos existentes; sin caché ni comprobación de saldo en la lista. La recuperación sigue requiriendo reintento del propietario; una ejecución incierta no se convierte en rechazo solo por rechazos posteriores. Las pruebas necesitan JDK 25; las integraciones y el recorrido necesitan Docker. Sin push ni actualización de dependencias.

Commits creados:

- `5dcd13e` — refactorización y pruebas de caracterización reorganizadas, mapper y especificación.
- `5288bb6` — destinatarios recientes, pruebas y extensión del recorrido existente.
- `docs(transaction): record refactor and recent recipients verification` — documentación final (commit que incorpora este informe).
