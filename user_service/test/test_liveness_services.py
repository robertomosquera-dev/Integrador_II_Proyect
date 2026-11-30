from unittest.mock import Mock
import pytest
from auth.service import AuthService
from biometrics.liveness import LivenessError


@pytest.mark.parametrize('operation', ['register', 'login'])
@pytest.mark.parametrize('status', [403, 503])
def test_gate_precedes_all_face_and_persistence(monkeypatch, operation, status, registration_request):
    gate = Mock(side_effect=LivenessError(status, 'Prueba'))
    monkeypatch.setattr('auth.service.require_liveness', gate, raising=False)
    decode = Mock()
    monkeypatch.setattr('auth.service.cv2.imdecode', decode)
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
