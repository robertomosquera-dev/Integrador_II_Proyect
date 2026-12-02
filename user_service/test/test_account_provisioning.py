from uuid import UUID
import pytest
from sqlalchemy import select, delete
from sqlalchemy.orm import Session
from users.models import UserEntity, UserPermissionEntity, UserCodeVerificationEntity
from users.repository import UserRepository, CodeRepository
from users.service import UserService
from permissions.repository import PermissionRepository
from permissions.service import PermissionService
from auth.router import complete_registration

@pytest.mark.parametrize('available',[True,False])
def test_registration_commits_before_http_and_never_loses_user(test_engine, registration_request, account_http, available):
    calls, hook = account_http
    with Session(test_engine) as session:
        service = UserService(UserRepository(session), PermissionService(PermissionRepository(session)), CodeRepository(session))
        saved = service.save_user(registration_request,[0.] * 128)
        def check_committed(call):
            with Session(test_engine) as independent:
                user = independent.get(UserEntity, saved.id)
                assert user is not None
                assert call == (str(saved.id), {'ownerFullName': f'{saved.names} {saved.surnames}', 'email': str(saved.email)})
            if not available: raise ConnectionError('offline')
        hook[0] = check_committed
        try:
            response = complete_registration(session, saved)
            assert response.accountProvisioningStatus == ('READY' if available else 'PENDING')
            assert len(calls) == 1
            with Session(test_engine) as independent: assert independent.get(UserEntity,saved.id) is not None
        finally:
            for model in (UserPermissionEntity,UserCodeVerificationEntity):
                session.execute(delete(model).where(model.user_id==saved.id))
            session.execute(delete(UserEntity).where(UserEntity.id==saved.id))
            session.commit()


@pytest.mark.parametrize('available', [True, False])
def test_valid_login_recovers_provisioning(auth_client, user_service, db_session, registration_request, account_http, available):
    calls, hook = account_http
    saved = user_service.save_user(registration_request,[0.] * 128)
    code = db_session.scalars(select(UserCodeVerificationEntity).where(UserCodeVerificationEntity.user_id==saved.id)).one().code
    user_service.activate_user(saved.id, code)
    if not available:
        def unavailable(call):
            raise TimeoutError('offline')
        hook[0] = unavailable
    response = auth_client.post('/auth/login/credentials/user',json={'document':saved.document,'password':registration_request.password,'mac_id':saved.mac_address})
    assert response.status_code == 200, response.text
    assert response.json()['accountProvisioningStatus'] == ('READY' if available else 'PENDING')
    assert response.json()['access_token']
    assert len(calls) == 1
    assert calls[0][0] == str(saved.id)


def test_rejected_registration_and_login_never_call_account(auth_client, registration_request, account_http):
    calls, _ = account_http
    response = auth_client.post('/auth/register/user', data={'request':'{}'},files={'face':('face.jpg',b'bad'),'face_video':('video.mp4',b'bad')})
    assert response.status_code == 422
    response = auth_client.post('/auth/login/credentials/user',json={'document':'unknown','password':'wrong','mac_id':'device'})
    assert response.status_code == 401
    assert calls == []


def test_rejected_credentials_inactive_user_and_device_challenge_do_not_provision(
    auth_client, user_service, db_session, registration_request, account_http
):
    calls, _ = account_http
    user = user_service.save_user(registration_request, [0.] * 128)
    credentials = {'document': user.document, 'password': registration_request.password, 'mac_id': user.mac_address}
    assert auth_client.post('/auth/login/credentials/user', json=credentials).status_code == 401
    code = db_session.scalars(select(UserCodeVerificationEntity).where(UserCodeVerificationEntity.user_id == user.id)).one().code
    user_service.activate_user(user.id, code)
    wrong_password = dict(credentials, password='incorrecta')
    assert auth_client.post('/auth/login/credentials/user', json=wrong_password).status_code == 401
    challenge = auth_client.post('/auth/login/credentials/user', json=dict(credentials, mac_id='new-device'))
    assert challenge.status_code == 202
    assert 'access_token' not in challenge.json()
    assert 'accountProvisioningStatus' not in challenge.json()
    assert calls == []
