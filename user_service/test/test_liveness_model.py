"""Smoke ONNX real: verifica compatibilidad, NO precisión PAD."""
import cv2
import numpy as np
from biometrics import landing_models
from biometrics.liveness import score_frame, evaluate_video, Decision


def test_real_onnx_output(registration_photo):
    frame = cv2.imdecode(np.frombuffer(registration_photo, np.uint8), cv2.IMREAD_COLOR)
    score = score_frame(frame, landing_models.crear_detector())
    assert score is not None and 0 <= score <= 1


def test_real_model_rejects_no_face_and_cleans(liveness_video, tmp_path, monkeypatch):
    monkeypatch.setattr('biometrics.liveness.tempfile.tempdir', str(tmp_path))
    model = landing_models.anti_spoof
    assert evaluate_video(liveness_video) == Decision.REJECTED
    assert evaluate_video(liveness_video) == Decision.REJECTED
    assert landing_models.anti_spoof is model
    assert list(tmp_path.iterdir()) == []


def test_missing_model_fails_closed(monkeypatch, liveness_video):
    monkeypatch.setattr(landing_models, 'anti_spoof', None)
    assert evaluate_video(liveness_video) == Decision.UNAVAILABLE
