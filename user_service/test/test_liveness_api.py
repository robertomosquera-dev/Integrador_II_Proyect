"""API + BD existente; decisiones PAD simuladas, sin evidencia de precisión."""
from unittest.mock import Mock
from uuid import UUID
import pytest
from sqlalchemy import select
from biometrics.liveness import Assessment, Decision
from users.models import UserEntity, UserStatus
from security.tokens import verify_access_token


@pytest.mark.parametrize('operation', ['register/user', 'login/face'])
@pytest.mark.parametrize('decision,status', [(Decision.REJECTED,403),(Decision.INSUFFICIENT,422),(Decision.UNAVAILABLE,503)])
def test_api_stops(auth_client, db_session, fake_redis, registration_request, registration_image, monkeypatch, operation, decision, status):
    monkeypatch.setattr('biometrics.liveness.evaluate_video', Mock(return_value=Assessment(decision)))
    facial = Mock()
    monkeypatch.setattr('biometrics.identity.photo_embedding', facial)
    response = auth_client.post('/auth/'+operation,
        data={'request':registration_request.model_dump_json(), 'mac_id':registration_request.mac_address},
        files={'face':('face.png',registration_image,'image/png'), 'face_video':('capture.mp4', b'video', 'video/mp4')})
    assert response.status_code == status, response.text
    messages = {
        403: 'Prueba de vida rechazada',
        422: 'Captura insuficiente. Repite el video con un solo rostro visible.',
        503: 'Evaluación de prueba de vida no disponible',
    }
    assert response.json() == {'code':status, 'isError':True, 'message': messages[status]}
    facial.assert_not_called()
    assert db_session.scalar(select(UserEntity).where(UserEntity.email == str(registration_request.email))) is None
    assert not any(key.startswith('session-') for key in fake_redis.values)


def test_api_accepted_preserves_identity_flow(auth_client, db_session, registration_request, registration_photo, monkeypatch):
    gate = Mock(return_value=Assessment(Decision.ACCEPTED))
    monkeypatch.setattr('biometrics.identity.capture_matches', Mock(return_value=True))
    monkeypatch.setattr('biometrics.liveness.evaluate_video', gate)
    files={'face':('face.jpg',registration_photo,'image/jpeg'), 'face_video':('capture.mp4',b'video','video/mp4')}
    response = auth_client.post('/auth/register/user', data={'request':registration_request.model_dump_json()}, files=files)
    assert response.status_code == 201, response.text
    user = db_session.get(UserEntity, UUID(response.json()['id']))
    assert len(user.embedding) == 128
    # Activation is outside this test's scope; prepare an active account directly.
    user.status = UserStatus.ACTIVE
    db_session.flush()
    response = auth_client.post('/auth/login/face', data={'mac_id':user.mac_address}, files=files)
    assert response.status_code == 200, response.text
    assert verify_access_token(response.json()['access_token']).subject_id == user.id
    assert gate.call_count == 2

@pytest.mark.parametrize('operation', ['register/user','login/face'])
@pytest.mark.parametrize('payload,status', [(b'',422),(b'corrupt',422),(b'x'*(10*1024*1024+1),413)])
def test_api_invalid_video_and_cleanup(auth_client, db_session, registration_request, registration_image, fake_redis, monkeypatch, tmp_path, operation, payload, status):
    monkeypatch.setattr('biometrics.liveness.tempfile.tempdir',str(tmp_path))
    response = auth_client.post('/auth/'+operation,
        data={'request':registration_request.model_dump_json(),'mac_id':registration_request.mac_address},
        files={'face':('face.png',registration_image,'image/png'),'face_video':('video.mp4',payload,'video/mp4')})
    assert response.status_code == status,response.text
    assert db_session.scalar(select(UserEntity).where(UserEntity.email == str(registration_request.email))) is None
    assert not any(key.startswith('session-') for key in fake_redis.values)
    assert list(tmp_path.iterdir()) == []


@pytest.mark.parametrize('operation', ['register/user','login/face'])
def test_api_video_required(auth_client,registration_request,registration_image,operation):
    response = auth_client.post('/auth/'+operation,
        data={'request':registration_request.model_dump_json(),'mac_id':registration_request.mac_address},
        files={'face':('face.png',registration_image,'image/png')})
    assert response.status_code == 422

@pytest.mark.parametrize('score,status',[(.99,201),(.01,403)])
def test_api_decodes_valid_video_with_simulated_model(auth_client, registration_request, registration_photo, monkeypatch, tmp_path, liveness_video, score, status):
    monkeypatch.setattr('biometrics.liveness.score_frame', Mock(return_value=score))
    monkeypatch.setattr('biometrics.identity.capture_matches', Mock(return_value=True))
    monkeypatch.setattr('biometrics.liveness.tempfile.tempdir', str(tmp_path))
    files={'face':('face.jpg',registration_photo,'image/jpeg'),'face_video':('capture.mp4',liveness_video,'video/mp4')}
    response = auth_client.post('/auth/register/user',data={'request':registration_request.model_dump_json()},files=files)
    assert response.status_code == status,response.text
    if status == 201:
        from users.models import UserStatus
        from auth.dependencies import get_auth_service
        from main import app
        service = app.dependency_overrides[get_auth_service]()
        user = service.user_repository.find_by_mac(registration_request.mac_address)
        user.status = UserStatus.ACTIVE
        service.user_repository.session.flush()
    response = auth_client.post('/auth/login/face',data={'mac_id':registration_request.mac_address},files=files)
    assert response.status_code == (200 if status == 201 else 403),response.text
    assert list(tmp_path.iterdir()) == []


def test_real_models_allow_holder_and_fail_closed(
    auth_client, db_session, registration_request, registration_photo, authorized_liveness_video,
    different_person_photo, fake_redis, monkeypatch,
):
    files = {
        'face': ('face.jpg', registration_photo, 'image/jpeg'),
        'face_video': ('capture.mp4', authorized_liveness_video, 'video/mp4'),
    }
    data = {'request': registration_request.model_dump_json(), 'mac_id': registration_request.mac_address}
    mismatched = {**files, 'face': ('different.jpg', different_person_photo, 'image/jpeg')}
    response = auth_client.post('/auth/register/user', data=data, files=mismatched)
    assert response.status_code == 422
    assert db_session.scalar(select(UserEntity).where(UserEntity.email == str(registration_request.email))) is None

    response = auth_client.post('/auth/register/user', data=data, files=files)
    assert response.status_code == 201
    user = db_session.get(UserEntity, UUID(response.json()['id']))
    user.status = UserStatus.ACTIVE
    db_session.flush()

    response = auth_client.post('/auth/login/face', data=data, files=mismatched)
    assert response.status_code == 401
    assert 'access_token' not in response.json()
    assert not any(key.startswith('session-') for key in fake_redis.values)

    response = auth_client.post('/auth/login/face', data=data, files=files)
    assert response.status_code == 200
    assert verify_access_token(response.json()['access_token']).subject_id == user.id

    for model in ('anti_spoof', 'reconocedor'):
        with monkeypatch.context() as patch:
            patch.setattr(f'biometrics.landing_models.{model}', None)
            response = auth_client.post('/auth/login/face', data=data, files=files)
        assert response.status_code == 503
        assert 'access_token' not in response.json()
        assert sum(key.startswith('session-') for key in fake_redis.values) == 1
