# Account — Bloque 2: consultas móviles

**Estado: COMPLETO.** Especificación: `docs/specs/account-mobile-queries.md`.

## Funcionalidades

- `GET /accounts/me/summary`: usuario actual, accountId/status, PEN, saldo total de todos
  sus productos, cantidad total (incluye cerrados) y cantidad ACTIVE; sin lista adicional.
- `GET /products/{productId}/history`: PageResponse (`content`, `page`, `size`,
  `totalElements`, `totalPages`), valores 0/20, size 1–100 y page ≥ 0. Orden fijo
  createdAt DESC/id DESC, paginación/conteo SQL y financiación incluida.
- `GET /products/{productId}/movements/{operationId}`: detalle de esa pareja;
  nombres existentes `operationType`, `direction`, `counterpartyCip`, currency del
  producto y campos opcionales almacenados. Inexistencia 400; producto ajeno 409.

La ruta anterior de movimientos conserva su contrato. Sin dependencias/migraciones
nuevas, cambios de estados/ledger/outbox, integración externa ni commits. Se preservaron
intactos los cambios pendientes del Bloque 1.

## Producción modificada (rutas bajo `account/src/main/java/com/bup/account/`)

- `application/dto/`: nuevos `AccountSummaryResponse.java`, `ProductMovementDetailResponse.java`.
- `application/port/in/`: nuevos `GetAccountSummaryUseCase.java`, `GetProductHistoryUseCase.java`,
  `GetProductMovementDetailUseCase.java`; ampliado `application/port/out/ProductMovementRepositoryPort.java`.
- `application/service/AccountService.java`, `ProductService.java` y `application/mapper/ProductMovementDtoMapper.java`.
- `infrastructure/controller/AccountController.java`, `ProductController.java`.
- `infrastructure/persistence/adapter/JpaProductMovementRepositoryAdapter.java` y
  `infrastructure/persistence/repository/SpringDataProductMovementRepository.java`.

## Pruebas y resultados

- Ampliadas `AccountServiceTest`, `ProductServiceTest`, `AccountControllerWebTest` y
  `ProductControllerWebTest`: cuenta ausente, propiedad antes de leer movimientos,
  rutas/JSON, defaults/límites y errores HTTP.
- Nueva `MobileQueriesIT`: resumen mixto/exclusión, historial con empate de fechas,
  páginas/conteo/financiación/vacío, detalle real y operación en otro producto.
  PostgreSQL compartido, providers existentes, Flyway y rollback; captura SQL comprueba
  recorte SQL y COUNT. Sin repetir la lógica de negocio en todas las capas.
- Rojos ejecutados antes de implementar: resumen sin método; historial (7 fallos por
  ruta ausente); detalle (404). Grupos afectados posteriores: 41, 45 y **84 correctas**.
- `./mvnw clean verify`: **254 correctas** (167 unitarias/HTTP + 87 integraciones),
  0 fallos, errores u omitidas; ejecutado una sola vez. Auditoría XML: 31 clases,
  sin duplicadas ni omitidas y sin intersección entre ejecutores. `git diff --check`
  correcto. Logs locales `/tmp/account-block2-*.log`.

**Limitaciones pendientes:** ninguna para estas tres consultas. Se mantiene el
mecanismo provisional de usuario actual, tal como se solicitó.
