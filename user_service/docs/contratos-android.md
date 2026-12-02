# Login de usuario para Android

`POST /auth/login/credentials/user` recibe JSON:

```json
{"document":"12345678","password":"clave123","mac_id":"dispositivo-123"}
```

- `document`: string obligatorio de 1 a 10 caracteres, número de DNI o pasaporte registrado. No se solicita el tipo de documento porque el número es único en el sistema.
- `password`: string obligatorio de 1 a 50 caracteres.
- `mac_id`: string obligatorio de 1 a 50 caracteres; debe coincidir con el `mac_address` registrado.

El correo ya no se acepta para el login de usuario. La cuenta debe estar activa. Una respuesta exitosa `200` contiene `{"access_token":"<JWT>","token_type":"bearer"}`. Enviar el token como `Authorization: Bearer <JWT>` en rutas protegidas.

Tras tres intentos fallidos de una cuenta identificada se bloquean los siguientes intentos durante 180 segundos por defecto. El tercer fallo responde `401`; los siguientes durante el bloqueo responden `429`. El contador se comparte con el login facial y se reinicia al iniciar sesión correctamente antes del bloqueo.

El registro y el login facial analizan `face_video` mediante PAD local antes del procesamiento facial. Contrato multipart y límites en [la especificación](specs/video-liveness.md). El código de activación se genera, aunque su envío todavía no está implementado.
