# Informe de validación biométrica de User Service

## Hallazgos

El mínimo de ocho muestras explica el rechazo descrito. Con el vector reportado, cinco superan 0.60 y el mínimo es 0.0354. El único video local disponible para el análisis dio ocho puntuaciones entre 0.9997 y 0.9999. Sus recortes tuvieron rostros detectables y dimensiones por encima del mínimo. El archivo que produjo las puntuaciones bajas no estaba entre los medios disponibles, así que la causa de esos fotogramas concretos queda sin verificar.

Se verificó el SHA-384 del `anti-spoof-mn3.onnx` de Open Model Zoo 2022.1. ONNX Runtime carga `actual_input_1`, RGB `float32` NCHW de 128×128, con la normalización publicada. `output1` contiene las probabilidades de persona real en el índice 0 y de ataque en el 1. El BGR descrito para el IR de OpenVINO corresponde a su conversión con inversión de canales. El recorte actual de YuNet utiliza el margen de referencia y el escalado cúbico. Las ocho muestras se distribuyen uniformemente. [Ficha del modelo](https://docs.openvino.ai/2023.3/omz_models_model_anti_spoof_mn3.html) · [Manifiesto ONNX 2022.1](https://raw.githubusercontent.com/openvinotoolkit/open_model_zoo/2022.1.0/models/public/anti-spoof-mn3/model.yml) · [Implementación del recorte](https://raw.githubusercontent.com/kprokofi/light-weight-face-anti-spoofing/master/demo_tools/wrapers.py)

Se reprodujeron dos defectos. El clasificador había aceptado nueve MP4 sintéticos, generados a partir de tres fotografías fijas a tres resoluciones. Además, una foto que coincidía con la referencia almacenada podía obtener un JWT junto con el video genuino de una persona distinta: el login anterior comparaba solo la foto con la referencia.

## Cambios y parámetros

| Comprobación | Regla efectiva |
|---|---|
| Clasificador de prueba de vida | 8 fotogramas, cada uno con un único rostro utilizable y `P(real) >= LIVENESS_THRESHOLD`. Valor predeterminado `0.60`. Se mantienen la detección, el margen, el preprocesamiento y los límites del video. |
| Contenido prácticamente congelado | Calcula luminancia 64×64 y toma la mayor diferencia absoluta media entre la primera muestra y las posteriores. Exige que el resultado alcance `LIVENESS_MIN_VARIATION`, con valor predeterminado `1.0`, expresado en niveles de gris de 0 a 255. Las nueve imágenes fijas codificadas dieron 0.1807–0.3525. El video genuino dio 25.0859. El criterio distingue esos casos y tiene alcance sobre contenido casi congelado. |
| Identidad | `FACE_COSINE_THRESHOLD` predeterminado `0.50` y configurable entre 0.50 y 1.00. SFace verifica cada muestra del video frente a la foto en registro. En login compara por separado la foto y cada muestra del video con la referencia del titular. |
| Fallos | 422 con instrucción de repetir ante muestras insuficientes o una foto de registro inválida o incompatible con el video. 403 para rechazo de prueba de vida. 401 para rechazo de identidad en login. 503 cuando la evaluación biométrica no está disponible. |

Un 5/8 o una mediana aceptarían el vector reportado, pese a tres salidas por debajo de 0.13; un 7/8 aún lo rechazaría. En el video genuino disponible y en los nueve clips de imagen fija, todas esas alternativas al mínimo aceptarían si solo se usa el clasificador. La evidencia sostuvo añadir el control de contenido congelado. No sostuvo relajar la agregación ni descartar muestras solo por su puntuación.

El flujo mantiene validación de archivos, prueba de vida, comparación de identidad y autenticación en ese orden. La separación está en `biometrics/liveness.py` y `biometrics/identity.py`. La API conserva rutas, campos multipart y contratos de sesión. [Especificación](../specs/biometric-validation.md)

## Verificaciones

- Fase roja con los modelos reales. El MP4 de imagen fija fue aceptado y el login con foto y video de personas distintas alcanzó la función de emisión del token, observada con un doble de prueba.
- Con la corrección, se rechazaron los nueve MP4 de imagen fija. El video local genuino pasó, el titular recibió un JWT válido y los intentos con identidad ajena no emitieron un token.
- Las pruebas de API verifican muestras insuficientes, video inválido, identidad ajena y modelos indisponibles. Usan los fixtures existentes con `user_service_test` en PostgreSQL, migrada a `b3c4d2e850a1`. Las decisiones simuladas se prueban aparte de la inferencia real.
- Suite afectada. 142 aprobadas y 3 omitidas por falta de ataques físicos.
- Suite completa de User Service. 265 aprobadas, 3 omitidas por falta de ataques físicos y 3 fallos ajenos al cambio. La línea base `21e4b06` reprodujo los tres fallos. Uno corresponde al listado de sesiones de administrador y dos invocan la activación sin el código requerido.

Desde `user_service/`, con las variables de captura locales usadas por los fixtures `ACCOUNT_E2E_FACE`, `ACCOUNT_E2E_FACE_OTHER`, `ACCOUNT_E2E_FACE_THIRD_PERSON` y `ACCOUNT_E2E_LIVE_VIDEO`:

```bash
.venv/bin/python -B -m pytest -q -rs --tb=line \
  test/test_liveness*.py test/test_register_user_integration.py \
  test/test_registration_session.py test/test_auth_service.py test/test_auth_router.py \
  test/test_login_lockout.py test/test_device_change.py test/test_openapi_contract.py
.venv/bin/python -B -m pytest -q -rs --tb=line test
```

Para la prueba de una segunda foto del mismo sujeto se empleó `ACCOUNT_E2E_FACE_THIRD` con un fotograma temporal del clip autorizado. Los archivos de prueba generados se retiraron al terminar.

## Evidencia pendiente

Hacen falta el clip que produjo las puntuaciones bajas, varias capturas genuinas de distintos titulares y teléfonos con variaciones de iluminación y enfoque, y clips obtenidos al filmar una foto impresa, una foto en pantalla y un video reproducido en pantalla. Las tres pruebas físicas quedan disponibles mediante `BIOMETRICS_PRINT_ATTACK_VIDEO`, `BIOMETRICS_SCREEN_PHOTO_ATTACK_VIDEO` y `BIOMETRICS_SCREEN_REPLAY_ATTACK_VIDEO`. El control de contenido congelado no acredita protección contra replays dinámicos ni frescura de captura. Con una sola captura genuina no se puede estimar la tasa de falsos rechazos ni elegir una agregación menos estricta.

## Commits

- `32179a0` Especificación de validación biométrica.
- `2f22aba` Comprobaciones de prueba de vida e identidad y sus pruebas.
