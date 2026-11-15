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

detector = cv2.FaceDetectorYN.create(
    model=str(YUNET_PATH),
    config="",
    input_size=(640,480)
)