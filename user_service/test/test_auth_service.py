from unittest.mock import Mock
from uuid import uuid7

import numpy as np
import pytest
from sqlalchemy.orm import Session

from admins.models import AdminStatus
from admins.schemas import AdminRequest, AdminUpdate
from admins.service import AdminService
from auth.exceptions import AuthenticationError
from auth.schemas import AdminLoginRequest, UserLoginRequest
from auth.service import AuthService
from permissions.models import PermissionEntity, PermissionTarget
from permissions.repository import PermissionRepository
from security.tokens import verify_access_token
from users.models import UserStatus
from users.schemas import UserRequest
from users.service import UserService


PASSWORD = "ClaveDePrueba123!"


def create_user(user_service: UserService):
    return user_service.save_user(UserRequest(
        names="Roberto Alonso",
        surnames="Mosquera Perales",
        email=f"auth-user-{uuid7()}@example.com",
        password=PASSWORD,
        phone="999999999",
        mac_address=f"device-{uuid7()}",
        document=str(uuid7().int)[:10],
    ), [0.0] * 128)


def create_admin(admin_service: AdminService):
    return admin_service.save_admin(AdminRequest(
        names="Ana María",
        surnames="García López",
        email=f"auth-admin-{uuid7()}@example.com",
        password=PASSWORD,
    ))


def user_login_request(document: str, password: str = PASSWORD, mac_id: str = "unknown-device"):
    return UserLoginRequest(document=document, password=password, mac_id=mac_id)


def admin_login_request(email: str, password: str = PASSWORD):
    return AdminLoginRequest(email=email, password=password)


def test_user_login_returns_token_with_permissions(
    auth_service: AuthService,
    user_service: UserService,
    permission_repository: PermissionRepository,
    activation_code,
):
    user = create_user(user_service)
    user_service.activate_user(user.id, activation_code(user.id))
    permission_repository.find_permissions_by_id = Mock(return_value=["users.read"])

    jti = str(uuid7())
    token = auth_service.login_user(user_login_request(user.document, mac_id=user.mac_address), jti=jti)
    payload = verify_access_token(token)

    assert payload.subject_id == user.id
    assert payload.principal_type == "user"
    assert payload.jti == jti
    assert payload.names == f"{user.names} {user.surnames}"
    assert payload.permissions == ["users.read"]
    permission_repository.find_permissions_by_id.assert_called_once_with(user.id, "user")


def test_admin_login_returns_token_with_permissions(
    auth_service: AuthService,
    admin_service: AdminService,
    permission_repository: PermissionRepository,
):
    admin = create_admin(admin_service)
    permission_repository.find_permissions_by_id = Mock(return_value=["admins.read"])

    token = auth_service.login_admin(admin_login_request(admin.email))
    payload = verify_access_token(token)

    assert payload.subject_id == admin.id
    assert payload.principal_type == "admin"
    assert payload.names == f"{admin.names} {admin.surnames}"
    assert payload.permissions == ["admins.read"]
    permission_repository.find_permissions_by_id.assert_called_once_with(admin.id, "admin")


@pytest.mark.parametrize("principal_type", ["user", "admin"])
def test_login_rejects_unknown_email(
    auth_service: AuthService,
    principal_type: str,
):
    with pytest.raises(AuthenticationError, match="No se pudo iniciar sesión"):
        if principal_type == "user":
            auth_service.login_user(user_login_request("9999999999"), jti=str(uuid7()))
        else:
            auth_service.login_admin(admin_login_request("unknown@example.com"))


def test_user_login_rejects_wrong_password(
    auth_service: AuthService,
    user_service: UserService,
):
    user = create_user(user_service)

    with pytest.raises(AuthenticationError, match="No se pudo iniciar sesión"):
        auth_service.login_user(user_login_request(user.document, "ClaveIncorrecta123!", user.mac_address), jti=str(uuid7()))


def test_user_login_requires_confirmation_for_another_device(
    auth_service: AuthService, device_change, registration_request,
):
    from auth.schemas import DeviceChangeRequired
    _, user = device_change
    request = user_login_request(user.document, registration_request.password, 'otro-dispositivo')
    assert isinstance(auth_service.login_user(request, jti=str(uuid7())), DeviceChangeRequired)


def test_admin_login_rejects_wrong_password(
    auth_service: AuthService,
    admin_service: AdminService,
):
    admin = create_admin(admin_service)

    with pytest.raises(AuthenticationError, match="No se pudo iniciar sesión"):
        auth_service.login_admin(admin_login_request(admin.email, "ClaveIncorrecta123!"))


@pytest.mark.parametrize("status", [
    UserStatus.INACTIVE,
    UserStatus.SUSPENDED,
    UserStatus.BLOCKED,
])
def test_user_login_rejects_non_active_status(
    auth_service: AuthService,
    user_service: UserService,
    status: UserStatus,
    activation_code,
):
    user = create_user(user_service)
    if status == UserStatus.SUSPENDED:
        user_service.activate_user(user.id, activation_code(user.id))
    if status != UserStatus.INACTIVE:
        user_service.change_status(user.id, status)

    with pytest.raises(AuthenticationError, match="No se pudo iniciar sesión"):
        auth_service.login_user(user_login_request(user.document, mac_id=user.mac_address), jti=str(uuid7()))


def test_admin_login_rejects_inactive_status(
    auth_service: AuthService,
    admin_service: AdminService,
):
    admin = create_admin(admin_service)
    admin_service.update_admin(
        AdminUpdate(names=admin.names, surnames=admin.surnames, status=AdminStatus.INACTIVE),
        admin.id,
    )

    with pytest.raises(AuthenticationError, match="No se pudo iniciar sesión"):
        auth_service.login_admin(admin_login_request(admin.email))


@pytest.mark.usefixtures("accepted_liveness")
def test_face_login_returns_user_token_with_permissions(
    auth_service: AuthService,
    registration_request: UserRequest,
    registration_photo: bytes,
    db_session: Session,
    activation_code,
):
    permission = PermissionEntity(
        id=uuid7(),
        name=f"users.face.test.{uuid7()}",
        target=PermissionTarget.USER,
    )
    db_session.add(permission)
    db_session.flush()

    user = auth_service.register_user(registration_request, registration_photo, b"")
    auth_service.user_service.activate_user(user.id, activation_code(user.id))
    token = auth_service.login_face_user(
        registration_request.mac_address,
        registration_photo,
        b"",
        jti=str(uuid7()),
    )
    payload = verify_access_token(token)

    assert payload.subject_id == user.id
    assert payload.principal_type == "user"
    assert permission.name in payload.permissions


@pytest.mark.usefixtures("accepted_liveness")
def test_face_login_rejects_unknown_mac(auth_service: AuthService):
    with pytest.raises(AuthenticationError, match="No se pudo iniciar sesión"):
        auth_service.login_face_user(f"unknown-{uuid7()}", b"invalid", b"", jti=str(uuid7()))


@pytest.mark.usefixtures("accepted_liveness")
def test_face_login_rejects_inactive_user(
    auth_service: AuthService,
    user_service: UserService,
):
    user = create_user(user_service)
    assert user.status == UserStatus.INACTIVE

    with pytest.raises(AuthenticationError, match="No se pudo iniciar sesión"):
        auth_service.login_face_user(user.mac_address, b"invalid", b"", jti=str(uuid7()))


@pytest.mark.usefixtures("accepted_liveness")
def test_face_login_rejects_low_similarity(
    auth_service: AuthService,
    registration_request: UserRequest,
    registration_photo: bytes,
    monkeypatch: pytest.MonkeyPatch,
    activation_code,
):
    user = auth_service.register_user(registration_request, registration_photo, b"")
    auth_service.user_service.activate_user(user.id, activation_code(user.id))
    recognizer = Mock()
    recognizer.match.return_value = 0.45
    monkeypatch.setattr("biometrics.landing_models.reconocedor", recognizer)
    monkeypatch.setattr(
        "biometrics.identity.generar_embedding",
        Mock(return_value=np.ones((1, 128), dtype=np.float32)),
    )

    with pytest.raises(AuthenticationError, match="No se pudo iniciar sesión"):
        auth_service.login_face_user(
            registration_request.mac_address,
            registration_photo,
            b"",
            jti=str(uuid7()),
        )
