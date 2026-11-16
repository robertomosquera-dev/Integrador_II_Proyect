# Bloqueo temporal de login de usuario

- El contador se identifica por UUID del usuario y se comparte entre credenciales y rostro. Identificadores que no correspondan a un usuario no crean contadores por usuario.
- El tercer fallo de autenticación bloquea durante 180 segundos, configurables a 30 para pruebas. Durante el bloqueo no se emiten tokens ni se crean sesiones.
- Tras vencer el bloqueo se permiten nuevos intentos. Un acceso correcto reinicia el contador; errores internos y de Redis no se contabilizan como fallos de autenticación.
- El registro, el estado persistente de usuario y el login de administradores conservan su comportamiento.
- El tercer fallo responde 401; los intentos posteriores durante el bloqueo responden 429. `LOGIN_LOCK_SECONDS` configura la duración, por defecto 180.
