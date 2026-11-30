import hashlib
import logging
from pathlib import Path
import cv2

RAIZ_PATH = Path(__file__).resolve().parent
YUNET_PATH = RAIZ_PATH / 'models' /'face_detection_yunet_2023mar.onnx'
SFACE_PATH = RAIZ_PATH / 'models' / 'face_recognition_sface_2021dec.onnx'

for path in [YUNET_PATH, SFACE_PATH]:
    if not path.is_file():
        raise FileNotFoundError(f"Path {path} does not exist")

reconocedor = cv2.FaceRecognizerSF.create(
    model=str(SFACE_PATH),
    config=""
)

def crear_detector():
    return cv2.FaceDetectorYN.create(
        model=str(YUNET_PATH),
        config="",
        input_size=(640, 480)
    )


detector = crear_detector()

ANTISPOOF_PATH = RAIZ_PATH / 'models' / 'anti-spoof-mn3.onnx'
ANTISPOOF_HASH = '6de4534964b723397b3e8c995cadcf43bc007cc2f9930b95ae25f76adccece5d1d4d058d0b15117b9e4a9f758424f92a'

try:
    import onnxruntime as ort

    if hashlib.sha384(ANTISPOOF_PATH.read_bytes()).hexdigest() != ANTISPOOF_HASH:
        raise ValueError("Checksum del modelo anti-spoof inválido")
    options = ort.SessionOptions()
    options.intra_op_num_threads = 1
    options.inter_op_num_threads = 1
    anti_spoof = ort.InferenceSession(
        str(ANTISPOOF_PATH),
        sess_options=options,
        providers=['CPUExecutionProvider'],
    )
    logging.getLogger('uvicorn.error.biometrics').info('[PAD] Modelo anti-spoof cargado en CPU')
except Exception as error:
    logging.getLogger('uvicorn.error.biometrics').error(
        '[PAD] No se pudo cargar anti-spoof: tipo de error=%s', type(error).__name__
    )
    # La API permanece disponible; la prueba de vida responderá 503.
    anti_spoof = None
