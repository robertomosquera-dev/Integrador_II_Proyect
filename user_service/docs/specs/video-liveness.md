# Prueba de vida por video (CDD / SDD)

Para el contrato vigente de la validación conjunta, consulta la [especificación de validación biométrica](../../../docs/specs/biometric-validation.md). Este documento conserva la evidencia del cambio inicial.

Contrato existente, sin renombrar campos: multipart POST /auth/register/user con
`request` (JSON UserRequest), `face` (foto), `face_video` (video); POST
/auth/login/face con `mac_id`, `face`, `face_video`. Ambos ya exigían video pero
lo ignoraban. Se mantienen las respuestas exitosas 201 y 200.

Primero validar datos y archivos; en AuthService.register_user y login_face_user,
antes de decodificar la foto, extraer embeddings, guardar o emitir JWT, exigir PAD.
La búsqueda para bloqueo de login sigue siendo anterior (no es procesamiento
biométrico). Se conservan transacciones y reglas de identidad existentes.

Video: MP4 (H.264 o MPEG-4), máximo 10 MiB, 1–10 segundos, 5–60 fps,
resolución entre 64 y 1920 por eje, máximo 600 fotogramas. Validar contenedor y
decodificación completa; seleccionar 8 fotogramas uniformemente distribuidos.
Foto: no vacía, máximo 10 MiB; conservar validación facial existente.
La inferencia se ejecuta en el proceso del backend, sin timeout que pueda
interrumpir código nativo. VideoCapture se libera en finally y el temporal se
elimina mediante un context manager, también en error. No almacenar videos.

Resultado interno: ACCEPTED, REJECTED, UNAVAILABLE. Solo ACCEPTED continúa.
Errores propios usan ExceptionHandlers/ErrorResponse: {code,isError,message}:
422 archivo inválido/límites de duración/resolución/fps, 413 tamaño,
403 PAD rechazado (incluye ausencia de un único rostro utilizable),
503 recurso no disponible o error de inferencia/configuración.
Campos ausentes o datos inválidos conservan 422 de FastAPI con `detail`.
Errores PAD no incrementan el contador existente de AuthenticationError.

Modelo elegido: anti-spoof-mn3 ONNX de Open Model Zoo 2022.1, MobileNetV3
entrenado en CelebA-Spoof; licencia MIT, ejecución CPU con onnxruntime ya presente.
YuNet existente solo localiza el recorte; SFace conserva la identificación.
Pesos en `biometrics/models/anti-spoof-mn3.onnx`, con licencia en
`biometrics/models/anti-spoof-mn3.LICENSE`. `landing_models` carga la sesión ONNX
una vez por proceso. Cada evaluación crea su detector YuNet usando la misma
función del cargador, sin compartir el detector mutable de identificación.
Se reutiliza `redimension_imagen` para localizar el recorte.

Fuente: https://github.com/openvinotoolkit/open_model_zoo/tree/master/models/public/anti-spoof-mn3
Pesos: https://storage.openvinotoolkit.org/repositories/open_model_zoo/public/2022.1/anti-spoof-mn3/anti-spoof-mn3.onnx
SHA-384 comprobado al cargar: `6de4534964b723397b3e8c995cadcf43bc007cc2f9930b95ae25f76adccece5d1d4d058d0b15117b9e4a9f758424f92a`.
Recorte de un solo rostro, ampliado x1.10 en ancho y x1.05 en alto, limitado
a la imagen y mínimo 32 píxeles por eje; resize cúbico, entrada RGB 128×128,
float32 NCHW `actual_input_1`. Restar [151.2405,119.5950,107.8395] y dividir
por [63.0105,56.4570,55.0035]. Salida `output1` [1,2]: [real, spoof], sin
aplicar otro softmax.

Aceptación exige que los 8 recortes tengan P(real) >= LIVENESS_THRESHOLD
(por defecto 0.60, antes 0.90). Este valor corresponde al criterio de la demo
del autor: rechazar P(spoof) > 0.4. No está calibrado para Android ni constituye
una garantía del proveedor. Se conserva la exigencia de aceptar los ocho recortes.
El servidor puede seguir imponiendo 0.90 mediante LIVENESS_THRESHOLD.
Fuente del margen y resize: https://github.com/kprokofi/light-weight-face-anti-spoofing/blob/master/demo_tools/wrapers.py
Fuente del umbral: https://github.com/kprokofi/light-weight-face-anti-spoofing/blob/master/demo/demo.py
El margen se aplica a YuNet; la demo usa otro detector, por lo que no se afirma
que ambos sistemas produzcan cajas idénticas. No se usa parpadeo ni movimiento.
Un video aceptado no demuestra frescura ni vincula criptográficamente la foto
al video. Sin desafío firmado y captura confiable, replay/inyección y mezcla de
identidades siguen siendo riesgos. No hay garantía de detección de todos los
ataques, especialmente fuera del dominio de entrenamiento.

TDD: primero pruebas aisladas de archivos, límites, agregación, ausencia de rostro,
fallos y limpieza; después orden/cortocircuito de servicios; finalmente multipart,
BD de pruebas existente, ausencia de persistencia/tokens y limpieza. Separar
smoke real de ONNX de decisiones simuladas. Videos sintéticos solo verifican
el transporte/decodificador. Pendiente corpus autorizado y etiquetado de capturas
reales, fotos impresas y pantallas/replays Android para medir errores y calibrar.
No crear BD, infraestructura ni ejecutar migraciones.

## Evidencia de ejecución y pendientes

- Rojo A: colección falla por ausencia de biometrics.liveness; verde posterior.
- Rojo B: cuatro pruebas de cortocircuito fallan antes de integrar AuthService;
  verde posterior. API valida el contrato ya existente, sin cambio de campos.
- Suite nueva: pruebas de límites, corruptos, agregación, salida inválida,
  errores y limpieza; servicios y API con BD user_service_test.
- Smoke real: ONNX sobre foto existente devuelve probabilidad válida; el modelo
  real rechaza video sin rostro y reutiliza la sesión ONNX. No mide precisión PAD.
- Regresiones existentes: 67 pasaron y 11 fallaron en la ejecución conjunta
  inicial (78 pruebas). Las 11 llaman activate_user(id) sin el parámetro code
  obligatorio del servicio actual; no se modificó la lógica de activación.
- Fixture test_engine ahora conecta únicamente a user_service_test existente;
  no conecta a desarrollo ni ejecuta CREATE DATABASE/create_all/migraciones.
- Android debe proporcionar clips MP4 de captura autorizada, orientados de forma
  correcta (rotación aplicada a píxeles), con un solo rostro visible, y corpus
  etiquetado de sujetos reales, impresiones y reproducciones en pantallas.
  No existen videos autorizados de ataques en este repositorio. Pendientes
  calibración del umbral, ensayo de H.264 de dispositivos y protocolo de desafío
  para frescura y vinculación de foto/video; no se afirma resistencia a replay.
- El límite de 10 MiB se aplica al archivo en el backend; el parser multipart
  puede recibir/escribir el cuerpo antes de esta validación. El despliegue debe
  limitar el cuerpo HTTP total para controlar recursos de recepción.

Verificación tras revisar el preprocesamiento y umbral: **56 aprobadas**, incluidas las regresiones
de registro y las pruebas de servicios, API y modelo real:

```sh
PYTHONDONTWRITEBYTECODE=1 .venv/bin/python -m pytest test/test_liveness.py test/test_liveness_model.py test/test_liveness_services.py test/test_liveness_api.py test/test_register_user_integration.py -q
```

Incluye ambos endpoints con MP4 decodificable y puntuación simulada, además de
los smoke reales separados en test_liveness_model.py. `git diff --check` pasó.


Prueba manual autorizada con captura del usuario (2026-11-30): el video de
7.768 s se rechazaba con mínimo 0.0731. Al aplicar el margen de referencia y
resize cúbico, el mínimo subió a 0.7727. Con el nuevo umbral de referencia 0.60,
las ocho muestras pasaron y curl obtuvo HTTP 200 en /auth/login/face con la
foto proporcionada. Con 0.90 todavía se rechaza: la corrección del recorte por
sí sola no resolvió el login. No se cambiaron el modelo ni la identificación.
No se guardaron capturas en el repositorio; se eliminó la imagen temporal de
inspección. Este ensayo confirma funcionamiento sobre una captura, no precisión
ni resistencia a ataques. La calibración con material etiquetado sigue pendiente.
