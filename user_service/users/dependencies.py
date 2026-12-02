from typing import Annotated

from fastapi import Depends

from dependencies import DbSessionDep
from permissions.dependencies import get_permission_service
from permissions.service import PermissionService

from .repository import UserRepository, CodeRepository
from .service import UserService


def get_user_repository(
    session: DbSessionDep,
) -> UserRepository:
    return UserRepository(session)


def get_user_service(
    repository: Annotated[
        UserRepository,
        Depends(get_user_repository),
    ],
    permission_service: Annotated[
        PermissionService,
        Depends(get_permission_service),
    ],
    session: DbSessionDep,
) -> UserService:
    return UserService(repository, permission_service, CodeRepository(session))
