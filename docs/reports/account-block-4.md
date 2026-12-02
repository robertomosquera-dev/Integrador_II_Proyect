# Account + User Service — Bloque 4

**Estado: INCOMPLETO.** Account y las regresiones User Service pasaron sus ejecuciones,
pero los recorridos conjuntos obligatorios no se ejecutaron: faltan los datos biométricos
requeridos. El runner compiló y paró antes de arrancar contenedores o servicios.

## Recorridos

1. **Registro y cuenta inicial:** no verificado por falta de `face.jpg` y video PAD bona fide.
   Registro, activación, login, resumen/productos y deduplicación están programados en el runner.
2. **Account caído y recuperación:** no verificado por la misma precondición biométrica.
   El runner detiene/reinicia Account y comprueba PENDING/READY sobre los procesos reales.
3. **Transferencia y consultas:** no verificado por la misma precondición. El runner contempla
   JWT reales, abono autorizado, idempotencia, saldos, historial, detalle, propiedad y 401.

Faltan estos recursos en `user_service/test/`:
`face.jpg`, `face_2.png`, `face_3.jpg` y `face-live.mp4`. Los tres primeros desbloquean
las diez regresiones de reconocimiento omitidas; el video debe producir aceptación del
modelo PAD real. Aparecieron en `docs` una foto y un video con nombres de WhatsApp; la foto
es de una persona real identificable y no cumple el requisito de recurso sintético y sin
datos personales. No usé ni moví esos archivos, ni sustituí los recursos por resultados
biométricos simulados.

## Cambios y verificación

- Se corrigió la exposición por defecto de `/admin/products/{id}/credit`: nuevo
  `SandboxCreditController` condicionado por `account.sandbox-credit.enabled`, apagado en
  configuración común y encendido explícitamente en `dev`/pruebas. La ruta sigue exigiendo
  `principal_type=admin` y `users.status.manage`.
- La prueba de contrato mostró que `ProductResponse` no devolvía `cardNumber`, requerido
  por el contrato actual de transferencia; se añadió y se prueba su serialización.
- `PostgreSqlTestConfiguration` comparte el factory de PostgreSQL `postgres:16-alpine`.
  `AccountUserSystem` es el punto único de prueba conjunta; genera llaves y token interno
  temporales, usa bases separadas y Redis de contenedor, arranca ambos procesos y apaga el
  scheduler outbox por configuración. User Service acepta rutas externas para sus llaves
  y host/puerto Redis con valores por defecto conservados.
- Pruebas Account afectadas: **33 aprobadas**. `./mvnw clean verify`: **182 unitarias/MVC
  y 90 integraciones aprobadas**, cero fallos/errores/omitidas; 33 suites, sin duplicados.
- User Service, PostgreSQL de pruebas aislado: **82 aprobadas, 10 omitidas** por los recursos
  biométricos. Esas diez no se consideran verificadas.
- `./scripts/account-e2e.sh`: compiló el runner; falló en la precondición y enumeró los
  cuatro archivos ausentes. No hubo comunicación HTTP conjunta real en esta ejecución.

Para repetir: `./scripts/account-e2e.sh` desde la raíz. Requiere Docker, `.venv` y modelos
locales existentes, además de estos archivos o sus rutas: `ACCOUNT_E2E_FACE`,
`ACCOUNT_E2E_FACE_OTHER`, `ACCOUNT_E2E_FACE_THIRD`, `ACCOUNT_E2E_LIVE_VIDEO`. El runner genera
issuer/audience iguales para ambos procesos, pareja RSA exclusiva y credencial interna; no
requiere valores secretos del usuario.

La prueba roja del DTO falló porque `cardNumber` no existía; pasó tras añadir el campo. La
prueba sandbox inicial no compilaba porque el controlador condicionado aún no existía; las
pruebas posteriores verificaron ruta apagada por defecto y 401/403 con el flag habilitado.
No se cambiaron transferencias, reglas biométricas ni dependencias. Sin commits.
