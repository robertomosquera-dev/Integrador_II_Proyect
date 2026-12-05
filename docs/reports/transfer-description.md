# Concepto de transferencias

## Causa y corrección

`POST /api/transaction/transfers` ya aceptaba y guardaba `description`. `AccountClient.execute` enviaba únicamente las cuentas, el CIP y el importe. El DTO de Account carecía del concepto y `TransferService` creaba el débito y el crédito sin asignarlo. Los DTO de historial y detalle, la columna `account_movements.description` y el evento de movimiento ya incluían el campo.

- Transaction serializa la descripción desde la solicitud guardada, también en reintentos. Account valida los 140 caracteres y guarda el mismo texto en ambos asientos dentro de la transacción del ledger.
- Las consultas y el evento de movimiento aprovechan los mapeos existentes. Los asientos antiguos, abonos y transferencias sin concepto conservan `null`. No se necesitó una migración ni un cambio en Gateway.
- Transaction rechaza con `409` la misma clave de cliente con otro concepto. El replay interno de Account recupera la operación ya ejecutada sin tocar los asientos, lo que preserva la recuperación de solicitudes anteriores al cambio.
- Los cambios de producción están en [AccountClient.java](../../Transaction/src/main/java/com/integrador/transaction/client/AccountClient.java), [TransferRequest.java](../../account/src/main/java/com/bup/account/application/dto/TransferRequest.java) y [TransferService.java](../../account/src/main/java/com/bup/account/application/service/TransferService.java).

## Lo que lee Android

| Operación | Campo |
|---|---|
| `POST /api/transaction/transfers` | `description` opcional y de hasta 140 caracteres. Los espacios se conservan. |
| `GET /api/account/products/{productId}/history` | `content[].description` |
| `GET /api/account/products/{productId}/movements/{operationId}` | `description` |
| STOMP `/user/queue/movements` | `data.description` |

Usa `description` como texto de concepto. `direction` y `operationType` permiten mostrar por separado la etiqueta de entrada o salida. El código de Android no está en este repositorio. [Guía de cuenta e historial](../android-banking.md) · [Contratos para Android](../android-api.md)

## Ejemplo observado a través de Gateway

La prueba usó JWT e `Idempotency-Key` de prueba y las bases aisladas del runner. Los identificadores son de ese recorrido.

Este cuerpo enviado a `POST /api/transaction/transfers` obtuvo HTTP `201`.

```json
{
  "productAccountNumber": "8605280470492053",
  "destinationCip": "90647207590192742556",
  "destinationAccountNumber": "5052001877662829",
  "amount": 250.00,
  "currency": "PEN",
  "description": "Pago del almuerzo"
}
```

Historial del emisor, `GET /api/account/products/070c3ffa-2cae-41eb-b6a5-522bb8619e5c/history`, fragmento de respuesta.

```json
{
  "content": [
    {
      "id": "94058e16-c1c4-4f61-a373-79b8783d03f9",
      "operationId": "6e57c917-dff4-4d52-b2cd-a50b2914be90",
      "direction": "DEBIT",
      "amount": 250.0,
      "description": "Pago del almuerzo"
    }
  ]
}
```

Historial del destinatario, `GET /api/account/products/14e0ac30-73df-444e-b7c0-f8edb83f8727/history`, fragmento de respuesta.

```json
{
  "content": [
    {
      "id": "e0076fdc-a69b-4dde-8c43-85c4104713e7",
      "operationId": "6e57c917-dff4-4d52-b2cd-a50b2914be90",
      "direction": "CREDIT",
      "amount": 250.0,
      "description": "Pago del almuerzo"
    }
  ]
}
```

Los dos GET de detalle usaron `/api/account/products/{productId}/movements/6e57c917-dff4-4d52-b2cd-a50b2914be90`. Estos son fragmentos de las respuestas, primero el emisor y luego el destinatario.

```json
{
  "id": "94058e16-c1c4-4f61-a373-79b8783d03f9",
  "productId": "070c3ffa-2cae-41eb-b6a5-522bb8619e5c",
  "operationId": "6e57c917-dff4-4d52-b2cd-a50b2914be90",
  "direction": "DEBIT",
  "currency": "PEN",
  "description": "Pago del almuerzo"
}
```

```json
{
  "id": "e0076fdc-a69b-4dde-8c43-85c4104713e7",
  "productId": "14e0ac30-73df-444e-b7c0-f8edb83f8727",
  "operationId": "6e57c917-dff4-4d52-b2cd-a50b2914be90",
  "direction": "CREDIT",
  "currency": "PEN",
  "description": "Pago del almuerzo"
}
```

## Verificación

- Antes de la corrección, el test de Transaction comprobó que la columna local contenía el concepto y ambos intentos HTTP lo omitían. Los dos casos de Account, con titulares distintos y con un mismo titular, recuperaron `null` de los asientos.
- `./scripts/account-e2e.sh transaction` aprobó con Gateway, Transaction y Account reales, PostgreSQL y Kafka aislados. Verificó los dos historiales, los dos detalles, STOMP, replay `200`, conflicto `409` al cambiar el concepto y un solo asiento por producto y operación.
- `cd Transaction && ./mvnw -o verify` aprobó 16 unitarias y 26 integraciones. La prueba de recuperación verificó que ambos intentos HTTP llevan el texto original, incluidos los espacios.
- `cd account && ./mvnw -o verify` aprobó 184 unitarias y 95 integraciones. Dos casos consultaron los asientos persistidos y sus respuestas HTTP con titulares distintos y con productos de un mismo titular. La transferencia sin concepto conservó `null` en las lecturas.
