from typing import Annotated

from fastapi import Depends

from admins.dependencies import get_admin_repository, get_admin_service
from admins.repository import AdminRepository
from admins.service import AdminService
from permissions.dependencies import get_permission_repository
from permissions.repository import PermissionRepository
from users.dependencies import get_user_repository
from users.repository import UserRepository

from .service import AuthService


def get_auth_service(
    user_repository: Annotated[UserRepository, Depends(get_user_repository)],
    admin_repository: Annotated[AdminRepository, Depends(get_admin_repository)],
    admin_service: Annotated[AdminService, Depends(get_admin_service)],
    permission_repository: Annotated[
        PermissionRepository,
        Depends(get_permission_repository),
    ],
) -> AuthService:
    return AuthService(
        user_repository=user_repository,
        admin_repository=admin_repository,
        admin_service=admin_service,
        permission_repository=permission_repository,
    )
