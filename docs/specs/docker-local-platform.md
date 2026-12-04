# Plataforma local en Compose

Desde un clon, Docker Compose construye las imágenes y publica Gateway en 8080 y Kafka UI en 7070. Gateway conserva sus contratos HTTP, JWT y multipart y enruta /admin/ al frontend estático. El perfil dev sigue admitiendo ejecución en el host.

Un PostgreSQL 16 con volumen por proyecto aloja cuatro bases. db-init comprueba su existencia en cada arranque. Alembic precede a la API Python y su relay. Flyway gestiona las tres bases Java. Kafka KRaft conserva topics, retenciones y volumen. El arranque espera a las dependencias saludables y al éxito de las tareas de inicialización.

La aceptación requiere construir con archivos versionados, arrancar sin configuración manual, comprobar OpenAPI y panel por Gateway y repetir el arranque conservando datos. El recorrido automático utiliza un proyecto separado, material biométrico externo autorizado y un único proveedor simulado (Resend). Comprueba autenticación, cuenta inicial, transferencia, replay, movimientos, destinatarios y entrega en Notification.
