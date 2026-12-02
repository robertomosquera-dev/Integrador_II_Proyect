from typing import Annotated

from fastapi import Depends

from dependencies import DbSessionDep
from .repository import PermissionRepository
from .service import PermissionService


def get_permission_repository(
    session: DbSessionDep,
) -> PermissionRepository:
    return PermissionRepository(session)


def get_permission_service(
    repository: Annotated[
        PermissionRepository,
        Depends(get_permission_repository),
    ],
) -> PermissionService:
    return PermissionService(repository)