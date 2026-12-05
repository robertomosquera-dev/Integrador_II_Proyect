# Validación biométrica de registro y login facial

## Contrato y criterios de aceptación

- Se conservan las rutas multipart de User Service, los campos `face`, `face_video`, `request` y `mac_id`, y las respuestas exitosas de registro y login. Los límites de archivo y video siguen definidos en [el contrato de video](../../user_service/docs/specs/video-liveness.md).
- El servicio valida archivos, aplica prueba de vida al video y después compara identidad. La foto y las muestras del video deben corresponder a la misma persona. En login, el titular debe coincidir con su referencia guardada. Solo entonces se puede emitir el JWT. Se conservan estado de cuenta, dispositivo, bloqueo y sesión.
- Un archivo inválido o un video sin suficientes muestras de rostro utilizable devuelve 422. El registro devuelve 422 con indicación para repetir si la foto no es utilizable o la foto y el video no coinciden. Una prueba de vida rechazada mantiene 403. Un modelo o configuración biométrica indisponible produce 503. El login conserva 401 para identidad incorrecta.
- La prueba de vida conserva el umbral por fotograma y las muestras uniformes de la política actual mientras falte un conjunto representativo para justificar una relajación. Se verifica además el contenido prácticamente congelado con un criterio de variación independiente de la salida del clasificador.
- El umbral de similitud facial se configura por separado y su valor predeterminado permanece en 0.50. Las pruebas simuladas comprueban orden y errores. Las pruebas con ONNX y SFace distinguen capturas reales, imágenes fijas codificadas como MP4 y cualquier ataque físico aportado y etiquetado.
- Los medios autorizados se leen localmente. Los recortes, el video y los embeddings no forman parte de Git ni del informe. Un MP4 de una imagen fija solo verifica ese caso controlado. La cobertura de impresiones, fotos mostradas en pantalla y replays grabados requiere material de esos ensayos.
