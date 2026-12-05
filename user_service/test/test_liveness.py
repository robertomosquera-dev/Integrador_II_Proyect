"""Decisiones simuladas: no evalúan resistencia a ataques."""
from unittest.mock import Mock
import cv2
import numpy as np
import pytest
from biometrics.liveness import Assessment, Decision, LivenessError, MAX_BYTES, evaluate_video, require_liveness


@pytest.mark.parametrize('score,expected', [
    (0.99, Decision.ACCEPTED),
    (0.1, Decision.REJECTED),
    (None, Decision.INSUFFICIENT),
])
def test_video_decision(liveness_video, monkeypatch, score, expected):
    scorer = Mock(return_value=score)
    monkeypatch.setattr('biometrics.liveness.score_frame', scorer)
    assert evaluate_video(liveness_video).decision == expected
    assert scorer.call_count == 8


@pytest.mark.parametrize('payload', [b'', b'not video', b'\x00' * 50])
def test_invalid_video(payload):
    with pytest.raises(LivenessError) as error:
        evaluate_video(payload)
    assert error.value.status_code == 422


def test_inference_failure(liveness_video, monkeypatch, caplog):
    monkeypatch.setattr(
        'biometrics.liveness.score_frame',
        Mock(side_effect=RuntimeError('contenido-privado-no-registrar')),
    )
    assert evaluate_video(liveness_video).decision == Decision.UNAVAILABLE
    assert 'tipo de error=RuntimeError' in caplog.text
    assert 'contenido-privado-no-registrar' not in caplog.text


def test_one_bad_frame_rejects(liveness_video, monkeypatch):
    monkeypatch.setattr('biometrics.liveness.score_frame', Mock(side_effect=[.99] * 7 + [.2]))
    assert evaluate_video(liveness_video).decision == Decision.REJECTED


@pytest.mark.parametrize('decision,status', [(Decision.REJECTED, 403), (Decision.INSUFFICIENT, 422), (Decision.UNAVAILABLE, 503)])
def test_gate_fails_closed(monkeypatch, decision, status):
    monkeypatch.setattr('biometrics.liveness.evaluate_video', Mock(return_value=Assessment(decision)))
    with pytest.raises(LivenessError) as error:
        require_liveness(b'video')
    assert error.value.status_code == status


@pytest.mark.parametrize('fps,count,size', [
    (10, 5, (64, 64)), (10, 110, (64, 64)), (2, 10, (64, 64)),
    (10, 20, (32, 32)), (61, 122, (64, 64)),
])
def test_video_limits(tmp_path, fps, count, size):
    path = tmp_path / 'limit.mp4'
    writer = cv2.VideoWriter(str(path), cv2.VideoWriter_fourcc(*'mp4v'), fps, size)
    try:
        for _ in range(count):
            writer.write(np.zeros((size[1], size[0], 3), np.uint8))
    finally:
        writer.release()
    with pytest.raises(LivenessError) as error:
        evaluate_video(path.read_bytes())
    assert error.value.status_code == 422


def test_size_limits():
    for data, status in [(b'', 422), (b'x' * (MAX_BYTES + 1), 413)]:
        with pytest.raises(LivenessError) as error:
            evaluate_video(data)
        assert error.value.status_code == status


@pytest.mark.parametrize('value', [float('nan'), float('inf'), 1.2, -.1])
def test_invalid_scores_fail_closed(liveness_video, monkeypatch, value):
    monkeypatch.setattr('biometrics.liveness.score_frame', Mock(return_value=value))
    assert evaluate_video(liveness_video).decision == Decision.UNAVAILABLE


@pytest.mark.parametrize('score', [.99, .1, RuntimeError('Fallo de inferencia')])
def test_results_clean_temp(liveness_video, monkeypatch, tmp_path, score):
    monkeypatch.setattr('biometrics.liveness.tempfile.tempdir', str(tmp_path))
    if isinstance(score, Exception):
        scorer = Mock(side_effect=score)
    else:
        scorer = Mock(return_value=score)
    monkeypatch.setattr('biometrics.liveness.score_frame', scorer)
    evaluate_video(liveness_video)
    assert list(tmp_path.iterdir()) == []


def test_decoder_failure_releases_capture_and_temp(liveness_video, monkeypatch, tmp_path):
    capture = Mock()
    capture.get.side_effect = cv2.error('Fallo del decodificador')
    monkeypatch.setattr('biometrics.liveness.cv2.VideoCapture', Mock(return_value=capture))
    monkeypatch.setattr('biometrics.liveness.tempfile.tempdir', str(tmp_path))
    with pytest.raises(LivenessError):
        evaluate_video(liveness_video)
    capture.release.assert_called_once()
    assert list(tmp_path.iterdir()) == []


@pytest.mark.parametrize('score, expected', [(.59, Decision.REJECTED), (.60, Decision.ACCEPTED)])
def test_reference_threshold(liveness_video, monkeypatch, score, expected):
    monkeypatch.delenv('LIVENESS_THRESHOLD', raising=False)
    monkeypatch.setattr('biometrics.liveness.score_frame', Mock(return_value=score))
    assert evaluate_video(liveness_video).decision == expected


def test_server_threshold_still_applies(liveness_video, monkeypatch):
    monkeypatch.setenv('LIVENESS_THRESHOLD', '.90')
    monkeypatch.setattr('biometrics.liveness.score_frame', Mock(return_value=.85))
    assert evaluate_video(liveness_video).decision == Decision.REJECTED


def test_crop_uses_reference_margin():
    from biometrics.liveness import crop_face
    frame = np.zeros((200, 200, 3), dtype=np.uint8)
    detector = Mock()
    detector.detect.return_value = (1, np.array([[50, 50, 100, 80]], dtype=np.float32))
    crop = crop_face(frame, detector)
    assert crop.shape == (84, 110, 3)


def test_preprocessing_matches_reference(monkeypatch):
    from biometrics.liveness import score_frame
    from biometrics import landing_models
    face = np.arange(48 * 48 * 3, dtype=np.uint8).reshape(48, 48, 3)
    monkeypatch.setattr('biometrics.liveness.crop_face', Mock(return_value=face))
    session = Mock()
    session.run.return_value = [np.array([[.8, .2]], dtype=np.float32)]
    monkeypatch.setattr(landing_models, 'anti_spoof', session)
    assert score_frame(face, Mock()) == pytest.approx(.8)
    tensor = session.run.call_args.args[1]['actual_input_1']
    rgb = cv2.cvtColor(cv2.resize(face, (128, 128), interpolation=cv2.INTER_CUBIC), cv2.COLOR_BGR2RGB)
    expected = (rgb.astype(np.float32) - np.array([151.2405, 119.5950, 107.8395], np.float32))
    expected /= np.array([63.0105, 56.4570, 55.0035], np.float32)
    np.testing.assert_allclose(tensor, expected.transpose(2, 0, 1)[None])


def test_insufficient_is_distinct_from_a_low_scoring_face(liveness_video, monkeypatch):
    monkeypatch.setattr('biometrics.liveness.score_frame', Mock(side_effect=[.99] * 7 + [None]))
    assert evaluate_video(liveness_video).decision == Decision.INSUFFICIENT
    monkeypatch.setattr('biometrics.liveness.score_frame', Mock(side_effect=[.99] * 7 + [.03]))
    assert evaluate_video(liveness_video).decision == Decision.REJECTED
