from uuid import uuid4
import cv2
import numpy as np
from unittest.mock import Mock
import pytest
from auth.service import AuthService
from biometrics.liveness import LivenessError


@pytest.mark.parametrize('operation', ['register', 'login'])
@pytest.mark.parametrize('status', [403, 422, 503])
def test_gate_precedes_all_face_and_persistence(monkeypatch, operation, status, registration_request):
    gate = Mock(side_effect=LivenessError(status, 'Prueba'))
    monkeypatch.setattr('auth.service.require_liveness', gate, raising=False)
    decode = Mock()
    monkeypatch.setattr('biometrics.identity.photo_embedding', decode)
    token = Mock()
    monkeypatch.setattr('auth.service.create_access_token', token)
    dependencies = [Mock() for _ in range(5)]
    service = AuthService(*dependencies)
    with pytest.raises(LivenessError):
        if operation == 'register':
            service.register_user(registration_request, b'face', b'video')
        else:
            service.login_face_user('device', b'face', b'video', 'jti')
    gate.assert_called_once_with(b'video')
    decode.assert_not_called()
    token.assert_not_called()
    for dependency in dependencies:
        assert dependency.mock_calls == []


def test_photo_of_holder_with_real_video_of_different_person_issues_no_token(
    different_person_photo, authorized_liveness_video, monkeypatch,
):
    from types import SimpleNamespace
    from biometrics import landing_models
    from biometrics.utils import redimension_imagen
    from auth.exceptions import AuthenticationError
    from users.models import UserStatus

    image = cv2.imdecode(np.frombuffer(different_person_photo, np.uint8), cv2.IMREAD_COLOR)
    image = redimension_imagen(*image.shape[:2], image)
    detector = landing_models.crear_detector()
    detector.setInputSize(image.shape[1::-1])
    _, faces = detector.detect(image)
    assert faces is not None and len(faces) == 1
    reference = landing_models.reconocedor.feature(landing_models.reconocedor.alignCrop(image, faces[0]))
    repository = Mock()
    repository.find_by_mac.return_value = SimpleNamespace(
        status=UserStatus.ACTIVE, embedding=reference.flatten().tolist(),
        id=uuid4(), names='Usuario', surnames='Prueba', email='fixture@example.com',
    )
    issue_token = Mock()
    monkeypatch.setattr('auth.service.create_access_token', issue_token)
    service = AuthService(repository, Mock(), Mock(), Mock(), Mock())
    with pytest.raises(AuthenticationError):
        service.login_face_user('device', different_person_photo, authorized_liveness_video, 'jti')
    issue_token.assert_not_called()


@pytest.mark.parametrize('value', ['.49', 'nan', '1.01', 'invalid'])
def test_identity_threshold_cannot_weaken_or_invalidate_comparison(monkeypatch, value):
    from biometrics.identity import IdentityUnavailable, identity_threshold

    monkeypatch.setenv('FACE_COSINE_THRESHOLD', value)
    with pytest.raises(IdentityUnavailable):
        identity_threshold()


def test_identity_missing_model_returns_503(registration_photo, monkeypatch):
    from biometrics.identity import IdentityUnavailable, photo_embedding

    monkeypatch.setattr('biometrics.landing_models.reconocedor', None)
    with pytest.raises(IdentityUnavailable) as error:
        photo_embedding(registration_photo)
    assert error.value.status_code == 503
