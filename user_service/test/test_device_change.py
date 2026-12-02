from datetime import datetime, timedelta, timezone
import pytest
from sqlalchemy import select
from auth.device_change import generate_code, credential_hash, DeviceChangeService
from auth.models import DeviceChangeRequest
from auth.schemas import UserLoginRequest, DeviceChangeRequired
from users.models import UserStatus
from security.passwords import verify_password




def test_secure_verifiers():
    code, verifier = generate_code()
    assert len(code) == 6 and code.isdecimal()
    assert code != verifier and verify_password(code, verifier)
    assert credential_hash('secret') != 'secret'
    assert credential_hash('secret') == credential_hash('secret')


def test_login_device_detection(device_change, auth_service, registration_request, db_session):
    service, user = device_change
    request = UserLoginRequest(document=user.document, password=registration_request.password, mac_id=user.mac_address)
    assert isinstance(auth_service.login_user(request, 'test-jti'), str)
    result = auth_service.login_user(request.model_copy(update={'mac_id':'new-device'}), 'test-jti')
    assert isinstance(result, DeviceChangeRequired)
    row = db_session.scalar(select(DeviceChangeRequest))
    assert row.old_device == user.mac_address
    assert row.new_device == 'new-device'
    assert row.credential_hash != result.temporary_credential
    assert row.status == 'pending'


def test_wrong_credentials_no_request(device_change, auth_service, registration_request, db_session):
    from auth.exceptions import AuthenticationError
    _, user = device_change
    request = UserLoginRequest(document=user.document, password='wrong', mac_id='new-device')
    with pytest.raises(AuthenticationError):
        auth_service.login_user(request, 'test-jti')
    assert db_session.scalar(select(DeviceChangeRequest)) is None


def start(service, user, monkeypatch, device='new-device'):
    monkeypatch.setenv('APP_ENV', 'development')
    monkeypatch.setenv('DEVICE_CHANGE_EXPOSE_CODE', 'true')
    challenge = service.create(user, device)
    result = service.request_code(challenge.temporary_credential)
    assert result.status_code == 200
    return challenge.temporary_credential, result.body['development_code']


def test_confirm_and_reuse(device_change, monkeypatch, db_session):
    service, user = device_change
    old = user.mac_address
    credential, code = start(service, user, monkeypatch)
    row = db_session.scalar(select(DeviceChangeRequest))
    assert user.mac_address == old
    assert row.code_hash != code and verify_password(code, row.code_hash)
    assert service.request_code(credential).status_code == 409
    result = service.confirm(credential, code)
    assert result.status_code == 200 and result.body['login_required']
    assert user.mac_address == 'new-device'
    assert row.status == 'completed' and row.code_hash is None and row.credential_hash is None
    assert service.confirm(credential, code).status_code == 401


def test_wrong_code_and_limit(device_change, monkeypatch, db_session):
    service, user = device_change
    old = user.mac_address
    credential, code = start(service, user, monkeypatch)
    wrong = '000000' if code != '000000' else '000001'
    for attempt in range(1, 6):
        result = service.confirm(credential, wrong)
        assert result.status_code == (429 if attempt == 5 else 400)
        db_session.expire_all()
        row = db_session.scalar(select(DeviceChangeRequest))
        assert row.attempts == attempt
        assert user.mac_address == old
    assert row.status == 'locked'
    assert service.confirm(credential, code).status_code == 401


@pytest.mark.parametrize('field', ['expires_at', 'code_expires_at'])
def test_expired(device_change, monkeypatch, db_session, field):
    service, user = device_change
    credential, code = start(service, user, monkeypatch)
    row = db_session.scalar(select(DeviceChangeRequest))
    setattr(row, field, datetime.now(timezone.utc) - timedelta(seconds=1))
    assert service.confirm(credential, code).status_code == 410
    assert row.status == 'expired'


def test_stale_request(device_change, monkeypatch):
    service, user = device_change
    first, code1 = start(service, user, monkeypatch, 'first-device')
    second, code2 = start(service, user, monkeypatch, 'second-device')
    assert service.confirm(first, code1).status_code == 200
    assert service.confirm(second, code2).status_code == 409
    assert user.mac_address == 'first-device'


@pytest.mark.parametrize('environment,enabled,status,exposed', [
    ('development', 'false', 200, False), ('production', 'false', 200, False),
    ('development', 'true', 200, True), ('production', 'true', 503, False),
])
def test_local_code_only(device_change, monkeypatch, environment, enabled, status, exposed):
    service, user = device_change
    monkeypatch.setenv('APP_ENV', environment)
    monkeypatch.setenv('DEVICE_CHANGE_EXPOSE_CODE', enabled)
    credential = service.create(user, 'new-device').temporary_credential
    result = service.request_code(credential)
    assert result.status_code == status
    assert ('development_code' in result.body) == exposed


def test_http_flow(device_change, auth_client, registration_request, fake_redis, monkeypatch, db_session):
    _, user = device_change
    monkeypatch.setenv('APP_ENV', 'development')
    monkeypatch.setenv('DEVICE_CHANGE_EXPOSE_CODE', 'true')
    old = user.mac_address
    credentials = {'document': user.document, 'password': registration_request.password, 'mac_id': old}
    normal = auth_client.post('/auth/login/credentials/user', json=credentials)
    assert normal.status_code == 200
    access = normal.json()['access_token']
    response = auth_client.post('/auth/login/credentials/user', json={**credentials, 'mac_id': 'new-device'})
    assert response.status_code == 202, response.text
    assert 'access_token' not in response.json()
    assert len([key for key in fake_redis.values if key.startswith('session-')]) == 1
    credential = response.json()['temporary_credential']
    assert auth_client.get('/users/me', headers={'Authorization': 'Bearer ' + credential}).status_code == 401
    response = auth_client.post('/auth/device-change/request', json={'temporary_credential': credential})
    assert response.status_code == 200, response.text
    code = response.json()['development_code']
    assert user.mac_address == old
    wrong = '000000' if code != '000000' else '000001'
    response = auth_client.post('/auth/device-change/confirm', json={'temporary_credential': credential, 'code': wrong})
    assert response.status_code == 400
    db_session.expire_all()
    assert db_session.scalar(select(DeviceChangeRequest)).attempts == 1
    assert user.mac_address == old
    response = auth_client.post('/auth/device-change/confirm', json={'temporary_credential': credential, 'code': code})
    assert response.status_code == 200, response.text
    assert response.json() == {'status': 'completed', 'login_required': True}
    assert auth_client.get('/users/me', headers={'Authorization': 'Bearer ' + access}).status_code == 401
    assert user.mac_address == 'new-device'
    assert auth_client.post('/auth/device-change/confirm', json={'temporary_credential': credential, 'code': code}).status_code == 401
    assert auth_client.post('/auth/login/credentials/user', json={**credentials, 'mac_id': 'new-device'}).status_code == 200


def test_http_no_code_by_default_and_cannot_replace_device(device_change, auth_client, registration_request, monkeypatch):
    _, user = device_change
    monkeypatch.delenv('DEVICE_CHANGE_EXPOSE_CODE', raising=False)
    response = auth_client.post('/auth/login/credentials/user', json={
        'document': user.document, 'password': registration_request.password, 'mac_id': 'new-device',
    })
    assert response.status_code == 202
    credential = response.json()['temporary_credential']
    assert auth_client.post('/auth/device-change/request', json={
        'temporary_credential': credential, 'new_device': 'injected-device',
    }).status_code == 422
    response = auth_client.post('/auth/device-change/request', json={'temporary_credential': credential})
    assert response.json() == {'status': 'awaiting_verification'}
    assert auth_client.post('/auth/device-change/anything', json={}).status_code == 401


def test_request_expired_before_generation(device_change, db_session):
    service, user = device_change
    credential = service.create(user, 'new-device').temporary_credential
    row = db_session.scalar(select(DeviceChangeRequest))
    row.expires_at = datetime.now(timezone.utc) - timedelta(seconds=1)
    assert service.request_code(credential).status_code == 410
    assert row.code_hash is None


def test_confirm_before_code_and_inactive_account(device_change, monkeypatch):
    service, user = device_change
    credential = service.create(user, 'new-device').temporary_credential
    assert service.confirm(credential, '123456').status_code == 409
    user.status = UserStatus.BLOCKED
    assert service.request_code(credential).status_code == 409


def test_occupied_device_rolls_back_change(device_change, user_service, registration_request, monkeypatch, db_session):
    service, user = device_change
    old = user.mac_address
    other_request = registration_request.model_copy(update={
        'document': '8765432100', 'email': 'other-' + str(user.id) + '@example.com', 'mac_address': 'occupied',
    })
    user_service.save_user(other_request, [0.] * 128)
    credential, code = start(service, user, monkeypatch, 'occupied')
    assert service.confirm(credential, code).status_code == 409
    assert user.mac_address == old
    assert db_session.scalar(select(DeviceChangeRequest)).status == 'cancelled'


def test_http_errors_preserve_attempts_with_transaction_dependency(
    device_change, auth_client, db_session, monkeypatch,
):
    from main import app
    from auth.dependencies import get_auth_service
    from users.dependencies import get_user_service
    from dependencies import get_db_session
    service, user = device_change
    credential, code = start(service, user, monkeypatch)
    wrong = '000000' if code != '000000' else '000001'
    # Misma sesión/conexión de conftest. El savepoint representa el límite
    # por petición sin confirmar datos personales de prueba en la base.
    def transactional_session():
        with db_session.begin_nested():
            yield db_session
    app.dependency_overrides.pop(get_auth_service)
    app.dependency_overrides.pop(get_user_service)
    app.dependency_overrides[get_db_session] = transactional_session
    response = auth_client.post('/auth/device-change/confirm', json={
        'temporary_credential': credential, 'code': wrong,
    })
    assert response.status_code == 400
    db_session.expire_all()
    assert db_session.scalar(select(DeviceChangeRequest)).attempts == 1


def test_redis_failure_rolls_back_confirmation(
    device_change, auth_client, db_session, fake_redis, monkeypatch,
):
    import json
    from unittest.mock import AsyncMock
    from main import app
    from auth.dependencies import get_auth_service
    from users.dependencies import get_user_service
    from dependencies import get_db_session
    service, user = device_change
    old = user.mac_address
    credential, code = start(service, user, monkeypatch)
    fake_redis.values['session-existing'] = json.dumps({
        'user_id': str(user.id), 'jti': 'existing', 'is_revoked': False,
    })
    monkeypatch.setattr('auth.router.revoke_user_session', AsyncMock(side_effect=RuntimeError('redis unavailable')))
    def transactional_session():
        with db_session.begin_nested():
            yield db_session
    app.dependency_overrides.pop(get_auth_service)
    app.dependency_overrides.pop(get_user_service)
    app.dependency_overrides[get_db_session] = transactional_session
    response = auth_client.post('/auth/device-change/confirm', json={
        'temporary_credential': credential, 'code': code,
    })
    assert response.status_code == 500
    db_session.expire_all()
    assert user.mac_address == old
    row = db_session.scalar(select(DeviceChangeRequest))
    assert row.status == 'awaiting_verification'
    assert row.credential_hash is not None


@pytest.mark.parametrize('case', ['password', 'unknown', 'inactive'])
def test_http_invalid_credentials_never_create_request(
    device_change, auth_client, registration_request, db_session, case,
):
    _, user = device_change
    payload = {'document': user.document, 'password': registration_request.password, 'mac_id': 'new-device'}
    if case == 'password':
        payload['password'] = 'incorrect'
    elif case == 'unknown':
        payload['document'] = '0000000000'
    else:
        user.status = UserStatus.INACTIVE
    response = auth_client.post('/auth/login/credentials/user', json=payload)
    assert response.status_code == 401
    assert response.json() == {'detail': 'Credenciales inválidas o cuenta no disponible'}
    assert db_session.scalar(select(DeviceChangeRequest)) is None


def test_pending_request_keeps_old_login_and_biometrics(
    device_change, auth_client, registration_request, monkeypatch,
):
    service, user = device_change
    old = user.mac_address
    embedding = list(user.embedding)
    start(service, user, monkeypatch)
    response = auth_client.post('/auth/login/credentials/user', json={
        'document': user.document, 'password': registration_request.password, 'mac_id': old,
    })
    assert response.status_code == 200
    assert user.mac_address == old and user.embedding == embedding


def test_device_request_uses_row_lock(device_change, db_session):
    from sqlalchemy import event
    service, user = device_change
    credential = service.create(user, 'new-device').temporary_credential
    statements = []
    def capture(state):
        if state.is_select:
            statements.append(str(state.statement))
    event.listen(db_session, 'do_orm_execute', capture)
    try:
        assert service.request_code(credential).status_code == 200
    finally:
        event.remove(db_session, 'do_orm_execute', capture)
    assert any('device_change_requests' in sql and 'FOR UPDATE' in sql for sql in statements)
    assert any('FROM users' in sql and 'FOR UPDATE' in sql for sql in statements)
