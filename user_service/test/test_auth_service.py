import pytest

from auth.exceptions import AuthenticationError
from auth.schemas import LoginRequest
from auth.service import AuthService
from users.models import UserStatus
from users.schemas import UserRequest
from users.service import UserService


PASSWORD = "ClaveDePrueba123!"


def create_user(user_service: UserService):
    return user_service.save_user(UserRequest(
        names="Roberto Alonso",
        surnames="Mosquera Perales",
        email="auth@example.com",
        password=PASSWORD,
        phone="999999999",
        mac_address="auth_device_01",
        document="77533368",
    ))


def test_login_with_valid_credentials(
    auth_service: AuthService,
    user_service: UserService,
):
    user = create_user(user_service)

    response = auth_service.login(LoginRequest(email=user.email, password=PASSWORD))

    assert response.id == user.id
    assert response.email == user.email
    assert "password_hash" not in response.model_dump()


def test_login_rejects_incorrect_password(
    auth_service: AuthService,
    user_service: UserService,
):
    user = create_user(user_service)

    with pytest.raises(AuthenticationError, match="No se pudo iniciar sesión"):
        auth_service.login(LoginRequest(email=user.email, password="ClaveIncorrecta123!"))


def test_login_rejects_unknown_email(auth_service: AuthService):
    with pytest.raises(AuthenticationError, match="No se pudo iniciar sesión"):
        auth_service.login(LoginRequest(email="desconocido@example.com", password=PASSWORD))


@pytest.mark.parametrize("status", [
    UserStatus.INACTIVE,
    UserStatus.SUSPENDED,
    UserStatus.BLOCKED,
])
def test_login_rejects_non_active_user(
    auth_service: AuthService,
    user_service: UserService,
    status: UserStatus,
):
    user = create_user(user_service)
    user_service.change_status(user.id, status)

    with pytest.raises(AuthenticationError, match="No se pudo iniciar sesión"):
        auth_service.login(LoginRequest(email=user.email, password=PASSWORD))
