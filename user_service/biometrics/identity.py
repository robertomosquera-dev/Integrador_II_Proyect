"""Extracción facial SFace y comparación independiente de la prueba de vida."""

import logging
import os
from threading import Lock

import cv2
import numpy as np

from biometrics import landing_models
from biometrics.utils import generar_embedding, redimension_imagen
from exception_handlers import ExceptionHandlers

log = logging.getLogger("uvicorn.error.biometrics")
_recognition_lock = Lock()


class InvalidCapture(ExceptionHandlers):
    status_code = 422


class IdentityUnavailable(ExceptionHandlers):
    status_code = 503

    def __init__(self):
        super().__init__('Evaluación de identidad facial no disponible')


def identity_threshold() -> float:
    try:
        threshold = float(os.getenv('FACE_COSINE_THRESHOLD', '0.50'))
    except ValueError as error:
        raise IdentityUnavailable() from error
    if not 0.50 <= threshold <= 1:
        raise IdentityUnavailable()
    return threshold


def template(vector) -> np.ndarray:
    encoding = np.asarray(vector, dtype=np.float32).reshape(-1)
    if encoding.size != 128 or not np.isfinite(encoding).all() or not np.any(encoding):
        raise ValueError('Referencia facial inválida')
    return encoding.reshape(1, 128)


def face_embedding(image, detector) -> np.ndarray:
    image = redimension_imagen(*image.shape[:2], image)
    detector.setInputSize(image.shape[1::-1])
    _, faces = detector.detect(image)
    if faces is None or len(faces) == 0:
        raise ValueError('No se detectó ningún rostro')
    if len(faces) != 1:
        raise ValueError('Solo se permite un rostro en la imagen')
    with _recognition_lock:
        return template(generar_embedding(image, faces[0], _recognizer())).copy()


def photo_embedding(photo: bytes) -> np.ndarray:
    try:
        image = cv2.imdecode(np.frombuffer(photo, dtype=np.uint8), cv2.IMREAD_COLOR)
        if image is None:
            raise ValueError('No se pudo cargar correctamente la fotografía')
        return face_embedding(image, landing_models.crear_detector())
    except cv2.error as error:
        raise IdentityUnavailable() from error


def matches(reference, encoding, threshold: float) -> bool:
    try:
        score = _recognizer().match(reference, encoding, cv2.FaceRecognizerSF_FR_COSINE)
    except cv2.error as error:
        raise IdentityUnavailable() from error
    return bool(np.isfinite(score) and score >= threshold)


def capture_matches(frames, reference, threshold: float) -> bool:
    try:
        detector = landing_models.crear_detector()
        return bool(frames) and all(matches(reference, face_embedding(frame, detector), threshold) for frame in frames)
    except ValueError:
        return False
    except cv2.error as error:
        raise IdentityUnavailable() from error


def _recognizer():
    if landing_models.reconocedor is None:
        log.error('[IDENTIDAD] Modelo de identidad no disponible')
        raise IdentityUnavailable()
    return landing_models.reconocedor
