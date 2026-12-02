# Account — Bloque 1: consistencia financiera

## Alcance y contratos conservados

Solo transferencias y ledger integrado (`ProductMovement`), idempotencia y outbox.
Java 21, Spring Boot 4 y dependencias actuales. Sin seguridad/User Service, broker,
otro historial, otro servicio ni cambios de endpoints. No se harán commits.

`POST /transfers`: `Idempotency-Key` obligatorio (1–64 caracteres), origen de 16
dígitos, CIP destino de 20, número destino de 16 e importe positivo con hasta
15 enteros/4 decimales. Éxito: 200 y `message/operationId`; cuenta/importe inválido:
400; fondos/estados/conflicto de clave: 409. La clave sigue siendo global, vinculada
al usuario y a los datos de la operación; se reutilizan tablas y eventos existentes.

La revisión inicial encontró Git limpio, sin archivos sin seguimiento ni diff.
El commit `0411424` contiene los traslados anteriores; siguen presentes las 27
clases de prueba. `TransferFlowIT`, `TransferServiceTest`, `TransferControllerWebTest`
y los tests de eventos ya protegen contratos que no se deben duplicar íntegramente.

## Aceptación y evidencia prevista

| Criterio | Garantía / pruebas |
| --- | --- |
| A — éxito | Débito/crédito por importe exacto, total conservado, dos movimientos con operationId común y saldos posteriores coherentes. Reutilizar `TransferFlowIT`, completar invariantes del libro y del outbox. |
| B — rollback | Fallos tras débito, primer movimiento, resultado idempotente e inserción outbox revierten saldos, libro, reserva y evento; reintento funciona. PostgreSQL real y fallo controlado sin interruptores de producción. Cubrir también la entrada pública sin clave. |
| C — idempotencia | Replay retorna mismo resultado sin nuevas escrituras; rechaza cambio de origen/destino/importe/usuario; 10.0 y 10.00 equivalentes. PostgreSQL real. |
| D — concurrencia | Fondos insuficientes para dos operaciones: solo una se aplica; misma clave simultánea: una operación; transferencias opuestas: terminan sin pérdida de dinero ni movimientos incoherentes. |
| E — reglas | Account vuelve a comprobar propiedad, importe, fondos, moneda PEN compatible, cuentas/productos activos y productos distintos. Reutilizar tests y añadir ramas faltantes con Mockito y persistencia donde corresponda. |

## Método y aislamiento

- Primero ejecutar cobertura actual de transferencias; nuevas pruebas antes de
  corregir producción. Lo que ya pase se conserva como caracterización, sin rojo artificial.
- Reutilizar `AccountIntegrationTest`, PostgreSQL `16-alpine`, Flyway, validación JPA,
  `DatabaseCleaner` y los Data Providers actuales. Conservar financiación y medir deltas.
- Outbox, repositorios y dispatcher internos reales. Solo Kafka externo simulado;
  para fallos tardíos, una suite explícita de inyección usa spies que ejecutan la
  escritura real y fallan después. No cambiar el esquema para provocar fallos.
- Verificar estado después de completar/abortar desde una transacción independiente.
- Concurrencia con hilos, transacciones y conexiones independientes, barrera explícita
  antes de reservar/leer y timeout máximo. Sin `Thread.sleep`. La coordinación debe
  demostrar solapamiento, no depender de azar o del tiempo de ejecución.
- Si aparece defecto, registrar rojo y causa antes de la corrección mínima. No editar
  migraciones aplicadas; nueva migración solo si una garantía del bloque la necesita.

## Verificación y entrega

Desde `account/`: grupos afectados con `-Dtest=... test`, luego `./mvnw test` y
`./mvnw clean verify`. Auditar reportes contra clases fuente: sin omitidas, duplicadas
ni deshabilitadas. Registrar resultados reales y límites en
`docs/reports/account-block-1.md`, junto con evidencia A–E y cambios de producción/esquema.
