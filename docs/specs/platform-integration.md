# Cierre de integración de plataforma

Gateway expone `http://localhost:8080/docs` como alias a su Swagger UI central. Documentos vivos: `/openapi/user`, `/openapi/account`, `/openapi/transaction`, con servers relativos `/api/user`, `/api/account`, `/api/transaction`; paths sin prefijos duplicados, URLs internas ni ejecución/aprovisionamiento internos. Se conservan multipart, esquemas y validaciones. Los tres usan `BearerAuth`; Swagger UI conserva autorización mediante su configuración estándar persistAuthorization. La política existente permite documentación pública; solo se incorpora el alias GET /docs a esa política.

User Service emite JWT RS256; Gateway, Account y Transaction validan firma, issuer, audience, expiración, sub UUID, principal_type y permissions. Bearer se reenvía intacto, identidad exclusivamente desde sub, sin sesiones compartidas ni identidad derivada de headers. Clave privada solo en User Service. Ausencia/token inválido/expirado: 401; tipo o permiso insuficiente: 403; propiedad según contratos existentes. Sin permisos implícitos para administradores.

Camino público único: POST `/api/transaction/transfers`, GET `/api/transaction/transfers/{id}`, POST `/api/transaction/transfers/{id}/retry`, GET `/api/transaction/transfers/recipients/recent`. Gateway bloquea POST `/api/account/transfers`, conservando POST /transfers interno entre Transaction y Account. Account oculta ejecución en su documento público sin eliminar el endpoint. Permanecen públicas autorizadas las consultas de resumen, productos, destinos y movimientos. Sin cambios de contrato financiero.

Se reutilizan scripts/account-e2e.sh y AccountUserSystem. El recorrido completo existente arranca User Service, Gateway, Account y Transaction, tres PostgreSQL 16 aislados y Redis exclusivo de User Service. Todas las acciones del cliente pasan por Gateway. Fixtures de permisos, financiación sandbox y consulta de códigos de activación son exclusivamente de pruebas; biometría y JWT reales, sin simulación HTTP/persistencia. Material biométrico autorizado mediante variables externas, nunca versionado. No se tocan contenedores o bases ajenos.

Criterios A–G:

- A: GET /docs redirige a UI central, selector con tres documentos, servers/prefijos y multipart/Bearer correctos, sin rutas internas. Configuración persistAuthorization activa; distinguir verificación JSON/config de interacción real en navegador en el informe.
- B: registro legítimo con foto/video, activación y login actuales, token real de User Service, READY, una cuenta/producto SAVINGS cero/PEN, login repetido sin duplicados.
- C: el mismo token de B consulta Account y Transaction y ambas lecturas corresponden al propietario; sin reemplazarlo por token fabricado.
- D: receptor mediante registro existente, financiación sandbox autorizada, transferencia vía Transaction, consulta, saldos conservados, historial/detalle y recientes, mismo operationId de Account.
- E: replay idéntico sin nuevos movimientos/eventos/destinos; importe distinto con misma clave da 409 y no mueve dinero.
- F: desde Gateway 401 ausente/inválido/expirado, 403 sin permiso/tipo, recursos ajenos denegados, headers falsos sin suplantación, rutas internas y ejecución directa Account bloqueadas; Account/Transaction rechazan también acceso directo sin JWT válido.
- G: reutilizar registro con Account detenido PENDING y login tras reinicio READY; conservar matriz existente de resultados inciertos de Transaction, sin nueva inyección.

CDD/SDD: contratos contrastados antes de producción y cambios acotados descritos aquí. TDD: caracterización existente, pruebas rojas por cada defecto y posterior implementación. Reutilizar infraestructura/config/providers existentes, sin reorganización general ni biblioteca de seguridad. Verificación final una vez por proyecto Java modificado, regresiones afectadas User Service y recorrido conjunto satisfactorio. Documentar comandos, resultados, omisiones y limitaciones reales; COMPLETO solo con evidencia de los criterios. Sin Kafka, dependencias nuevas, push ni funcionalidades adicionales.
