"""PAD sobre fotogramas; no garantiza la detección de cualquier reproducción."""
from dataclasses import dataclass
from enum import Enum
import logging
import os
import tempfile

import cv2
import numpy as np

from biometrics import landing_models
from biometrics.utils import redimension_imagen
from exception_handlers import ExceptionHandlers

log = logging.getLogger("uvicorn.error.biometrics")

MAX_BYTES = 10 * 1024 * 1024
FRAME_SAMPLES = 8


class Decision(str, Enum):
    ACCEPTED = 'accepted'
    REJECTED = 'rejected'
    INSUFFICIENT = 'insufficient'
    UNAVAILABLE = 'unavailable'


@dataclass(frozen=True)
class Assessment:
    decision: Decision
    frames: tuple[np.ndarray, ...] = ()


class LivenessError(ExceptionHandlers):
    def __init__(self, status_code, message):
        super().__init__(message)
        self.status_code = status_code


def validate_size(data):
    if not data:
        log.warning('[PAD] Archivo biométrico vacío')
        raise LivenessError(422, 'Archivo biométrico vacío')
    if len(data) > MAX_BYTES:
        log.warning('[PAD] Archivo demasiado grande: bytes=%d límite=%d', len(data), MAX_BYTES)
        raise LivenessError(413, 'Archivo biométrico demasiado grande')


def read_frames(path):
    error_message = 'Video inválido o fuera de los límites admitidos'
    with open(path, 'rb') as stream:
        header = stream.read(12)
    if len(header) < 12 or header[4:8] != b'ftyp':
        log.warning('[PAD] Cabecera inválida: se requiere un contenedor MP4')
        raise LivenessError(422, error_message)

    capture = cv2.VideoCapture(str(path))
    try:
        fps = capture.get(cv2.CAP_PROP_FPS)
        count = capture.get(cv2.CAP_PROP_FRAME_COUNT)
        width = capture.get(cv2.CAP_PROP_FRAME_WIDTH)
        height = capture.get(cv2.CAP_PROP_FRAME_HEIGHT)
        codec = capture.get(cv2.CAP_PROP_FOURCC)
        log.info(
            '[PAD] Video: fps=%.3f fotogramas=%s resolución=%sx%s fourcc=%s',
            fps, count, width, height, codec,
        )
        allowed = [cv2.VideoWriter_fourcc(*name) for name in ('avc1', 'h264', 'mp4v', 'FMP4')]
        if not all(np.isfinite(value) for value in (fps, count, width, height)):
            log.warning('[PAD] Metadatos no finitos')
            raise LivenessError(422, error_message)
        if not (5 <= fps <= 60 and FRAME_SAMPLES <= count <= 600):
            log.warning('[PAD] Fuera de límites: fps admitidos=5–60, fotogramas=8–600')
            raise LivenessError(422, error_message)
        log.info('[PAD] Duración=%.3f s (admitida: 1–10 s)', count / fps)
        if not (1 <= count / fps <= 10 and 64 <= width <= 1920 and 64 <= height <= 1920):
            log.warning('[PAD] Duración o resolución fuera de límites (64–1920 por eje)')
            raise LivenessError(422, error_message)
        if codec not in allowed:
            log.warning('[PAD] Códec no admitido: se requiere H.264 o MPEG-4')
            raise LivenessError(422, error_message)

        selected = set(np.linspace(0, int(count) - 1, FRAME_SAMPLES, dtype=int))
        frames = []
        actual = 0
        while True:
            ok, frame = capture.read()
            if not ok:
                break
            if frame.shape[:2] != (int(height), int(width)) or actual >= 600:
                log.warning('[PAD] Fotograma=%d: resolución cambiante o exceso de fotogramas', actual)
                raise LivenessError(422, error_message)
            if actual in selected:
                frames.append(frame)
            actual += 1
        if actual != int(count) or len(frames) != FRAME_SAMPLES:
            log.warning('[PAD] Decodificación incompleta: leídos=%d esperados=%d muestras=%d', actual, count, len(frames))
            raise LivenessError(422, error_message)
        log.info('[PAD] Video decodificado: muestras en índices=%s', sorted(int(index) for index in selected))
        return frames
    except cv2.error as error:
        log.error('[PAD] Fallo del decodificador OpenCV')
        raise LivenessError(422, error_message) from error
    finally:
        capture.release()


def crop_face(frame, detector):
    height, width = frame.shape[:2]
    small = redimension_imagen(height, width, frame)
    small_height, small_width = small.shape[:2]
    detector.setInputSize((small_width, small_height))
    _, faces = detector.detect(small)
    if faces is None or len(faces) != 1:
        count = 0 if faces is None else len(faces)
        log.warning('[PAD] Rostro no utilizable: detectados=%d, requerido=1', count)
        return None

    x, y, face_width, face_height = faces[0, :4]
    scale_x = width / small_width
    scale_y = height / small_height
    x1 = int(x * scale_x)
    y1 = int(y * scale_y)
    x2 = int((x + face_width) * scale_x)
    y2 = int((y + face_height) * scale_y)
    # Margen de la demo del autor: ancho x1.10, alto x1.05.
    margin_x = (x2 - x1) * 0.05
    margin_y = (y2 - y1) * 0.025
    x1 = max(0, int(x1 - margin_x))
    y1 = max(0, int(y1 - margin_y))
    x2 = min(width, int(x2 + margin_x))
    y2 = min(height, int(y2 + margin_y))
    if min(x2 - x1, y2 - y1) < 32:
        log.warning('[PAD] Recorte insuficiente: %dx%d, mínimo=32 por eje', x2 - x1, y2 - y1)
        return None
    return frame[y1:y2, x1:x2]


def score_frame(frame, detector):
    face = crop_face(frame, detector)
    if face is None:
        return None
    resized = cv2.resize(face, (128, 128), interpolation=cv2.INTER_CUBIC)
    rgb = cv2.cvtColor(resized, cv2.COLOR_BGR2RGB).astype(np.float32)
    mean = np.array([151.2405, 119.5950, 107.8395], dtype=np.float32)
    scale = np.array([63.0105, 56.4570, 55.0035], dtype=np.float32)
    normalized = (rgb - mean) / scale
    tensor = normalized.transpose(2, 0, 1)[None]
    output = landing_models.anti_spoof.run(['output1'], {'actual_input_1': tensor})[0]
    if output.shape != (1, 2) or not np.isfinite(output).all():
        log.error('[PAD] Salida ONNX con forma incorrecta o valores no finitos')
        raise ValueError('Salida del modelo anti-spoof inválida')
    if (output < 0).any() or (output > 1).any() or not np.isclose(output.sum(), 1, atol=.001):
        log.error('[PAD] Salida ONNX fuera de rango o probabilidades que no suman uno')
        raise ValueError('Probabilidades del modelo anti-spoof inválidas')
    return float(output[0, 0])  # [real, spoof]; la salida ya contiene probabilidades.


def frame_variation(frames):
    """Variación de luminancia global, reducida para atenuar el ruido de compresión."""
    def signature(frame):
        gray = cv2.cvtColor(frame, cv2.COLOR_BGR2GRAY)
        return cv2.resize(gray, (64, 64), interpolation=cv2.INTER_AREA).astype(np.int16)

    reference = signature(frames[0])
    return max(float(np.abs(signature(frame) - reference).mean()) for frame in frames[1:])


def evaluate_video(video) -> Assessment:
    validate_size(video)
    try:
        with tempfile.NamedTemporaryFile(suffix='.mp4', prefix='liveness-') as temporary:
            temporary.write(video)
            temporary.flush()
            frames = read_frames(temporary.name)

        if landing_models.anti_spoof is None:
            log.error('[PAD] Modelo anti-spoof no disponible; revisar el log de carga')
            return Assessment(Decision.UNAVAILABLE)
        threshold = float(os.getenv('LIVENESS_THRESHOLD', '.60'))
        min_variation = float(os.getenv('LIVENESS_MIN_VARIATION', '1.0'))
        if not (.5 < threshold <= 1 and 0 < min_variation <= 255):
            log.error('[PAD] Configuración de prueba de vida inválida')
            return Assessment(Decision.UNAVAILABLE)

        detector = landing_models.crear_detector()
        scores = [score_frame(frame, detector) for frame in frames]
        valid = [score for score in scores if score is not None]
        if any(not np.isfinite(score) or not 0 <= score <= 1 for score in valid):
            log.error('[PAD] Evaluación no disponible: puntuación inválida')
            return Assessment(Decision.UNAVAILABLE)
        if len(valid) != FRAME_SAMPLES:
            log.info('[PAD] Captura insuficiente: %d/%d muestras con un rostro utilizable', len(valid), FRAME_SAMPLES)
            return Assessment(Decision.INSUFFICIENT)
        if min(valid) < threshold:
            log.info('[PAD] Rechazado por el clasificador')
            return Assessment(Decision.REJECTED)
        if frame_variation(frames) < min_variation:
            log.info('[PAD] Rechazado por falta de variación visual')
            return Assessment(Decision.REJECTED)
        log.info('[PAD] Captura aceptada')
        return Assessment(Decision.ACCEPTED, tuple(frames))
    except LivenessError:
        raise
    except Exception as error:
        log.error('[PAD] Evaluación no disponible: tipo de error=%s', type(error).__name__)
        return Assessment(Decision.UNAVAILABLE)


def require_liveness(video) -> tuple[np.ndarray, ...]:
    assessment = evaluate_video(video)
    if assessment.decision == Decision.INSUFFICIENT:
        raise LivenessError(422, 'Captura insuficiente. Repite el video con un solo rostro visible.')
    if assessment.decision == Decision.REJECTED:
        raise LivenessError(403, 'Prueba de vida rechazada')
    if assessment.decision != Decision.ACCEPTED:
        raise LivenessError(503, 'Evaluación de prueba de vida no disponible')
    return assessment.frames
