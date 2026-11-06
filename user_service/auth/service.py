from users.repository import UserRepository
from users.schemas import UserResponse
from users.models import UserStatus, UserEntity

from security.passwords import verify_password,hash_password
from .exceptions import AuthenticationError
from .schemas import LoginRequest

from security.tokens import create_access_token

DUMMY_PASSWORD_HASH = hash_password("clave-ficticia-de-comprobacion")

class AuthService:

    def __init__(
            self,
            user_repository:UserRepository
    ):
        self.user_repository = user_repository

    def login(self, request: LoginRequest) -> UserResponse:
        user = self.user_repository.find_by_email(
            str(request.email)
        )

        if user is None:
            verify_password(request.password, DUMMY_PASSWORD_HASH)
            raise AuthenticationError("No se pudo iniciar sesión")

        password_verified = verify_password(
            request.password,
            user.password_hash,
        )

        if not password_verified:
            raise AuthenticationError("No se pudo iniciar sesión")

        if user.status != UserStatus.ACTIVE:
            raise AuthenticationError("No se pudo iniciar sesión")

        return UserResponse.model_validate(user)
