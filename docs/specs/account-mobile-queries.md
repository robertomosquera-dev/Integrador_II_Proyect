# Account — Bloque 2: consultas móviles

Solo tres consultas de lectura. Se conservan las rutas anteriores, el usuario actual
de `CurrentUserPort`, los errores de `GlobalExceptionHandler` y los datos almacenados.
Sin cambios de transferencias/ledger/estados/outbox, dependencias, migraciones ni commits.
Los cambios pendientes del Bloque 1 se preservan sin revisarlos.

| Endpoint nuevo | Contrato definitivo |
| --- | --- |
| `GET /accounts/me/summary` | `accountId`, `status` (AccountStatus), `currency: PEN`, `totalBalance` (BigDecimal), `productsCount`, `activeProductsCount`. Usuario del contexto, sin parámetro userId. Cuenta todos los productos propios, también cerrados, y suma también INACTIVE; sin lista de productos. |
| `GET /products/{productId}/history?page=0&size=20` | `PageResponse<ProductMovementResponse>`: `content`, `page`, `size`, `totalElements`, `totalPages`. Page ≥ 0, size 1–100, inválidos 400. Orden fijo `createdAt DESC, id DESC`; consulta y conteo en PostgreSQL, incluyendo financiación y sin paginación en memoria. Vacío: content vacío, totalElements/totalPages 0. |
| `GET /products/{productId}/movements/{operationId}` | `id`, `operationId`, `productId`, **`operationType`** (String existente, equivalente a type), `direction` (MovementDirection), `amount`, `currency` del producto, `balanceAfter`, **`counterpartyCip`** (nombre existente), `description`, `createdAt`. Campos opcionales almacenados pueden ser null. Búsqueda por producto Y operación, sin reconstrucción externa. |

Antes de consultar historial/detalle se comprueba propiedad del producto. Se conserva
la convención actual: inexistencia → IllegalArgumentException/400; producto ajeno →
IllegalStateException/409. Cuenta ausente sigue `Account not found for user: ...`.
Operación no asociada al producto se trata como inexistente. No se exige estado
ACTIVE para consultar. `GET /products/{productId}/movements` permanece sin cambios.

## Implementación y pruebas acotadas

- Reutilizar AccountService/ProductService, mappers, puertos de repositorio y PageResponse;
  añadir los tres puertos de entrada y solo los DTO de resumen/detalle que faltan.
- Resumen: cuenta actual y productos propios ya disponibles por repositorio; suma
  BigDecimal y conteos de todos/ACTIVE, sin cambiar la consulta de lista existente.
- Historial: Pageable fijo construido en el servicio y Page real de Spring Data.
- Detalle: finder compuesto y mapeo del producto/currency; no cambiar ProductMovement.
- Unitarias: cuenta ausente y rechazo previo de productos ajenos, sin leer movimientos.
- MVC: nuevas rutas/JSON, valores por defecto y límites de página; errores existentes.
- PostgreSQL compartido: resumen con activos/inactivos/cerrado/otro usuario; historial
  con fechas empatadas, páginas/conteo/financiación y vacío; detalle y operación ajena.
  Reutilizar configuración/proveedores actuales, Flyway y rollback de fixtures.

Por comportamiento nuevo: ejecutar primero su prueba roja, implementar lo mínimo y
volver a ejecutar el grupo afectado. No duplicar la misma comprobación en todas las capas.
Al finalizar ejecutar **una vez** `./mvnw clean verify`; repetir solo ante correcciones
posteriores. Entrega: `docs/reports/account-block-2.md`, máximo una página, con endpoints,
archivos modificados, resultados reales y estado COMPLETO/INCOMPLETO.
