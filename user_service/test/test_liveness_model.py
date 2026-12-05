"""Validación con ONNX real y material autorizado, sin medir tasas poblacionales."""
import os
from pathlib import Path
import pytest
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
    assert evaluate_video(liveness_video).decision == Decision.INSUFFICIENT
    assert evaluate_video(liveness_video).decision == Decision.INSUFFICIENT
    assert landing_models.anti_spoof is model
    assert list(tmp_path.iterdir()) == []


def test_missing_model_fails_closed(monkeypatch, liveness_video):
    monkeypatch.setattr(landing_models, 'anti_spoof', None)
    assert evaluate_video(liveness_video).decision == Decision.UNAVAILABLE


def test_genuine_video_with_model(authorized_liveness_video):
    assert evaluate_video(authorized_liveness_video).decision == Decision.ACCEPTED


@pytest.mark.parametrize('size', [(320, 480), (480, 640), (720, 960)])
@pytest.mark.parametrize('fixture', ['registration_photo', 'different_person_photo', 'third_person_photo'])
def test_rejects_mp4_of_a_fixed_photo_with_model(request, fixture, size, tmp_path):
    photo = request.getfixturevalue(fixture)
    face = cv2.imdecode(np.frombuffer(photo, np.uint8), cv2.IMREAD_COLOR)
    image = cv2.resize(face, size, interpolation=cv2.INTER_AREA)
    path = tmp_path / 'fixed-photo.mp4'
    writer = cv2.VideoWriter(str(path), cv2.VideoWriter_fourcc(*'mp4v'), 15, size)
    assert writer.isOpened()
    try:
        for _ in range(45):
            writer.write(image)
    finally:
        writer.release()
    try:
        assert evaluate_video(path.read_bytes()).decision == Decision.REJECTED
    finally:
        path.unlink()


@pytest.mark.parametrize('setting', [
    'BIOMETRICS_PRINT_ATTACK_VIDEO', 'BIOMETRICS_SCREEN_PHOTO_ATTACK_VIDEO',
    'BIOMETRICS_SCREEN_REPLAY_ATTACK_VIDEO',
])
def test_real_physical_attack_is_rejected(setting):
    path = os.getenv(setting)
    if not path:
        pytest.skip(f'Proporciona una captura autorizada en {setting}')
    assert evaluate_video(Path(path).read_bytes()).decision == Decision.REJECTED
