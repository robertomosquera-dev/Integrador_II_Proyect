from typing import Annotated

from fastapi import Depends

from dependencies import DbSessionDep
from permissions.dependencies import get_permission_service
from permissions.service import PermissionService

from .repository import AdminRepository
from .service import AdminService


def get_admin_repository(
    session: DbSessionDep,
) -> AdminRepository:
    return AdminRepository(session)


def get_admin_service(
    repository: Annotated[
        AdminRepository,
        Depends(get_admin_repository),
    ],
    permission_service: Annotated[
        PermissionService,
        Depends(get_permission_service),
    ],
) -> AdminService:
    return AdminService(repository, permission_service)