from admins.models import AdminEntity, AdminStatus
from admins.repository import AdminRepository
from permissions.repository import PermissionRepository
from security.passwords import hash_password, verify_password
from security.tokens import create_access_token
from users.models import UserEntity, UserStatus
from users.repository import UserRepository

from .exceptions import AuthenticationError
from .schemas import LoginRequest

DUMMY_PASSWORD_HASH = hash_password("clave-ficticia-de-comprobacion")

class AuthService:
    def __init__(
        self,
        user_repository: UserRepository,
        admin_repository: AdminRepository,
        permission_repository: PermissionRepository,
    ):
        self.user_repository = user_repository
        self.admin_repository = admin_repository
        self.permission_repository = permission_repository

    def login(self, request: LoginRequest) -> str:

        if request.principal_type == "user":
            entity = self.user_validate(
                str(request.email),
                request.password,
            )
        else:
            entity = self.admin_validate(
                str(request.email),
                request.password,
            )

        permissions = self.permission_repository.find_permissions_by_id(
            entity.id,
            request.principal_type,
        )

        return create_access_token(
            subject=entity.id,
            principal_type=request.principal_type,
            names=f"{entity.names} {entity.surnames}",
            permissions=permissions,
        )

    def user_validate(
            self,
            email: str,
            password_login: str,
    ) -> UserEntity:
        user = self.user_repository.find_by_email(email)

        if user is None:
            verify_password(password_login, DUMMY_PASSWORD_HASH)
            raise AuthenticationError("No se pudo iniciar sesión")

        self.validate_password(
            password_login,
            user.password_hash,
        )

        if user.status != UserStatus.ACTIVE:
            raise AuthenticationError("No se pudo iniciar sesión")

        return user

    def admin_validate(
            self,
            email: str,
            password_login: str,
    ) -> AdminEntity:
        admin = self.admin_repository.find_by_email(email)

        if admin is None:
            verify_password(password_login, DUMMY_PASSWORD_HASH)
            raise AuthenticationError("No se pudo iniciar sesión")

        self.validate_password(
            password_login,
            admin.password_hash,
        )

        if admin.status != AdminStatus.ACTIVE:
            raise AuthenticationError("No se pudo iniciar sesión")

        return admin

    @staticmethod
    def validate_password(
            password_login: str,
            password_hash: str,
    ) -> None:
        if not verify_password(password_login, password_hash):
            raise AuthenticationError("No se pudo iniciar sesión")