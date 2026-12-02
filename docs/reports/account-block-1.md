# Account — Bloque 1

## Estado

**COMPLETO — criterios A–E verificados.** Alcance: transferencias y ledger integrado, sin otro
historial, dependencias nuevas ni trabajo en otros bloques. No se hicieron commits.
La especificación está en `docs/specs/account-financial-consistency.md`.

## CDD y evidencia

Git comenzó limpio, sin archivos sin seguimiento. El commit `0411424` contiene los
traslados de pruebas de la refactorización; sus ubicaciones actuales se comprobaron.
La línea base específica de transferencias pasó: 36 casos de `TransferServiceTest`,
`TransferControllerWebTest` y `TransferFlowIT`.

| Criterio | Estado | Evidencia reutilizada o añadida |
| --- | --- | --- |
| A | Cumplido | `TransferFlowIT.registra_los_dos_movimientos` conserva financiación y comprueba libro/saldos; `TransferConsistencyFlowIT.compatibility_entry_commits_balances_movements_result_and_outbox_together` comprueba también conservación del total, resultado y evento. |
| B | Cumplido | `TransferFailureInjectionIT.late_failure_rolls_back_every_write_and_same_key_can_retry`: fallo después de débito, primer movimiento, resultado idempotente y outbox. Cada spy escribe realmente antes de fallar y verifica la escritura dentro de la transacción; la comparación posterior usa otra transacción. También se prueba la sobrecarga sin clave y overflow real de PostgreSQL en destino. |
| C | Cumplido | `TransferConsistencyFlowIT.numerically_equal_amount_replays_without_new_ledger_or_outbox_writes` y `reused_key_with_different_data_or_user_has_no_financial_effect` (origen, CIP, número destino, importe y usuario); se conserva el replay HTTP de `TransferFlowIT`. |
| D | Cumplido | `TransferConcurrencyFlowIT`: fondos en competencia, misma clave simultánea y sentidos opuestos. Dos conexiones PostgreSQL distintas comprobadas con `pg_backend_pid`, barrera dentro de transacciones reales antes de escribir, deadline conjunto de 15 s y espera máxima de cierre de 5 s. Sin sleeps. |
| E | Cumplido | `TransferServiceTest` conserva propiedad, fondos, importe positivo y mismo producto; añade matriz de monedas y estados de ambos productos/cuentas, y límites de precisión. Los HTTP existentes se mantienen. |

`TransferLedgerFixture` reutiliza providers y servicios reales para abrir/financiar;
no es un provider con acceso a DB. Sus snapshots usan `REQUIRES_NEW`; comprueban el
libro conservando ambos abonos, pares por operationId y cadenas de saldos posteriores
sin asumir orden temporal entre hilos. PostgreSQL/Flyway/limpieza siguen compartidos.
El outbox y publishers son reales; solo la frontera Kafka externa está simulada.

## Defectos y correcciones mínimas

1. **Entrada Java sin clave sin transacción:** su llamada interna no atravesaba el
   proxy transaccional; el test rojo produjo `JpaSystemException` por asociación lazy
   sin sesión. Se añadió `@Transactional` a esa entrada. Ahora confirma o revierte
   saldos, movimientos, reserva y evento como la entrada HTTP/con clave.
2. **Precisión validada solo en HTTP:** una llamada directa con `10.00001` se
   completaba con redondeo SQL a `10.0000`; `0.00001` y un importe de 16 enteros
   fallaban por restricciones de DB. Se validan 15 enteros/4 decimales en el servicio
   antes de reservar, con `INVALID_AMOUNT`. Se probó además un exponente extremo
   que desbordaba la resta de enteros del guard nuevo; el cálculo ahora usa `long`.

Único archivo de producción modificado: `application/service/TransferService.java`.
Sin cambios de esquema/migraciones ni contratos HTTP: su validación y estados se
conservan. La validación adicional protege también la API Java. La sobrecarga sin
clave sigue generando una clave nueva por llamada; replay estable requiere clave.

## Ejecuciones

Comandos desde `account/`; logs locales `/tmp/account-block1-*.log`.

| Comando/grupo | Resultado real |
| --- | --- |
| `-Dtest='TransferServiceTest,TransferControllerWebTest,TransferFlowIT' test` | 36 correctos, línea base |
| Precisión unitaria antes de corregir | 3 fallos esperados: no rechazaba con INVALID_AMOUNT |
| Entrada sin clave antes de corregir | 1 error por ausencia de transacción/sesión |
| Precisión real y fallo tardío sin clave antes de corregir | 4 fallos esperados; incluye transferencia redondeada que no se rechazó |
| Primer grupo con correcciones | 4 fallos de la fixture: Spring traducía su IllegalStateException en repositorios; se cambió a una excepción controlada específica, sin debilitar las comprobaciones financieras |
| `-Dtest='TransferServiceTest,TransferConsistencyFlowIT,TransferFailureInjectionIT,TransferConcurrencyFlowIT' test` | 49 correctos tras ajustar la fixture |
| Límite de exponente del guard nuevo, antes de ampliar a long | 4 casos, 1 fallo esperado |
| `./mvnw test` | 153 correctos, sin Docker ni IT; log `account-block1-test.log` |
| `./mvnw clean verify` | 153 Surefire + 81 Failsafe = 234 correctos; 0 fallos, errores u omitidos; log `account-block1-clean-verify.log` |

Los tests rojos se ejecutaron antes de cada corrección; las garantías que ya
funcionaban se conservaron como caracterización, sin fallos artificiales.

## Límites y auditoría final

Auditoría XML tras `clean verify`: 30 clases fuente con pruebas, 16 en Surefire y
14 en Failsafe; ninguna clase/caso duplicado, inesperado u omitido, sin intersección
entre ejecutores ni pruebas deshabilitadas. Todos los métodos anteriores permanecen.
Se añadieron 36 casos: 17 unitarios y 19 de integración. `git diff --check` correcto.

Sin bloqueos pendientes para A–E. Las pruebas usan PostgreSQL real mediante Docker
y se ejecutaron fuera del sandbox por Mockito. Kafka no se inició ni se verificó su
transporte: el outbox real sí se comprobó. El error SQL de overflow en el log es un
fallo financiero provocado y comprobado, no un fallo de la suite final.
