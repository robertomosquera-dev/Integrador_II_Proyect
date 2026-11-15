from unittest.mock import Mock
from uuid import uuid7

import numpy as np
import pytest
from sqlalchemy.orm import Session

from admins.models import AdminStatus
from admins.schemas import AdminRequest, AdminUpdate
from admins.service import AdminService
from auth.exceptions import AuthenticationError
from auth.schemas import LoginRequest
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


def login_request(email: str, principal_type: str, password: str = PASSWORD):
    return LoginRequest(email=email, password=password, principal_type=principal_type)


def test_user_login_returns_token_with_permissions(
    auth_service: AuthService,
    user_service: UserService,
    permission_repository: PermissionRepository,
):
    user = create_user(user_service)
    permission_repository.find_permissions_by_id = Mock(return_value=["users.read"])

    token = auth_service.login(login_request(user.email, "user"))
    payload = verify_access_token(token)

    assert payload.subject_id == user.id
    assert payload.principal_type == "user"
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

    token = auth_service.login(login_request(admin.email, "admin"))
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
        auth_service.login(login_request("unknown@example.com", principal_type))


def test_user_login_rejects_wrong_password(
    auth_service: AuthService,
    user_service: UserService,
):
    user = create_user(user_service)

    with pytest.raises(AuthenticationError, match="No se pudo iniciar sesión"):
        auth_service.login(login_request(user.email, "user", "ClaveIncorrecta123!"))


def test_admin_login_rejects_wrong_password(
    auth_service: AuthService,
    admin_service: AdminService,
):
    admin = create_admin(admin_service)

    with pytest.raises(AuthenticationError, match="No se pudo iniciar sesión"):
        auth_service.login(login_request(admin.email, "admin", "ClaveIncorrecta123!"))


@pytest.mark.parametrize("status", [
    UserStatus.INACTIVE,
    UserStatus.SUSPENDED,
    UserStatus.BLOCKED,
])
def test_user_login_rejects_non_active_status(
    auth_service: AuthService,
    user_service: UserService,
    status: UserStatus,
):
    user = create_user(user_service)
    user_service.change_status(user.id, status)

    with pytest.raises(AuthenticationError, match="No se pudo iniciar sesión"):
        auth_service.login(login_request(user.email, "user"))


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
        auth_service.login(login_request(admin.email, "admin"))


def test_face_login_returns_user_token_with_permissions(
    auth_service: AuthService,
    registration_request: UserRequest,
    registration_photo: bytes,
    db_session: Session,
):
    permission = PermissionEntity(
        id=uuid7(),
        name=f"users.face.test.{uuid7()}",
        target=PermissionTarget.USER,
    )
    db_session.add(permission)
    db_session.flush()

    user = auth_service.register_user(registration_request, registration_photo, b"")
    token = auth_service.login_face_user(
        registration_request.mac_address,
        registration_photo,
        b"",
    )
    payload = verify_access_token(token)

    assert payload.subject_id == user.id
    assert payload.principal_type == "user"
    assert permission.name in payload.permissions


def test_face_login_rejects_unknown_mac(auth_service: AuthService):
    with pytest.raises(AuthenticationError, match="No se pudo iniciar sesión"):
        auth_service.login_face_user(f"unknown-{uuid7()}", b"invalid", b"")


def test_face_login_rejects_inactive_user(
    auth_service: AuthService,
    user_service: UserService,
):
    user = create_user(user_service)
    user_service.change_status(user.id, UserStatus.INACTIVE)

    with pytest.raises(AuthenticationError, match="No se pudo iniciar sesión"):
        auth_service.login_face_user(user.mac_address, b"invalid", b"")


def test_face_login_rejects_low_similarity(
    auth_service: AuthService,
    registration_request: UserRequest,
    registration_photo: bytes,
    monkeypatch: pytest.MonkeyPatch,
):
    auth_service.register_user(registration_request, registration_photo, b"")
    recognizer = Mock()
    recognizer.match.return_value = 0.45
    monkeypatch.setattr("auth.service.reconocedor", recognizer)
    monkeypatch.setattr(
        "auth.service.generar_embedding",
        Mock(return_value=np.ones((1, 128), dtype=np.float32)),
    )

    with pytest.raises(AuthenticationError, match="No se pudo iniciar sesión"):
        auth_service.login_face_user(
            registration_request.mac_address,
            registration_photo,
            b"",
        )
