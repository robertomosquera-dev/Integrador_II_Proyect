from typing import Annotated
from uuid import UUID

from fastapi import APIRouter, Depends, status, Query, HTTPException

from security.dependencies import get_current_token, require_access
from users.dependencies import get_user_service
from users.models import UserStatus
from users.schemas import UserResponse, UserUpdate, UserPage
from users.service import UserService

from .dependencies import get_admin_service
from .schemas import AdminResponse, AdminUpdate
from .service import AdminService


router = APIRouter(
    tags=["Administradores"],
    dependencies=[Depends(get_current_token)],
)
AdminServiceDep = Annotated[AdminService, Depends(get_admin_service)]
UserServiceDep = Annotated[UserService, Depends(get_user_service)]


def target_user(service: UserService, user_id: UUID):
    try:
        return service.get_user_by_id(user_id)
    except ValueError as error:
        raise HTTPException(404, str(error)) from error


@router.get('/users', response_model=UserPage,
            dependencies=[Depends(require_access('admin', 'admins.read'))])
def list_users(service: UserServiceDep, page: int = Query(0, ge=0),
               size: int = Query(20, ge=1, le=100), q: str = Query('', max_length=100)):
    return service.list_users(page, size, q)


@router.get('/users/{user_id}', response_model=UserResponse,
            dependencies=[Depends(require_access('admin', 'admins.read'))])
def get_user(user_id: UUID, service: UserServiceDep):
    return target_user(service, user_id)


@router.patch('/users/{user_id}', response_model=UserResponse,
              dependencies=[Depends(require_access('admin', 'users.status.manage'))])
def edit_user(user_id: UUID, data: UserUpdate, service: UserServiceDep):
    target_user(service, user_id)
    return service.update_user(data, user_id)


@router.get(
    "/{admin_id}",
    response_model=AdminResponse,
    status_code=status.HTTP_200_OK,
    dependencies=[Depends(require_access("admin", "admins.read"))],
)
def get_admin_by_id(admin_id: UUID, service: AdminServiceDep) -> AdminResponse:
    return service.get_admin_by_id(admin_id)


@router.patch(
    "/update/{admin_id}",
    response_model=AdminResponse,
    status_code=status.HTTP_200_OK,
    dependencies=[Depends(require_access("admin", "admins.update"))],
)
def update_admin(
    admin_id: UUID,
    data: AdminUpdate,
    service: AdminServiceDep,
) -> AdminResponse:
    return service.update_admin(data, admin_id)


@router.patch(
    "/users/{user_id}/change-status",
    status_code=status.HTTP_204_NO_CONTENT,
    dependencies=[Depends(require_access("admin", "users.status.manage"))],
)
def change_user_status(
    user_id: UUID,
    new_status: UserStatus,
    service: UserServiceDep,
) -> None:
    target_user(service, user_id)
    try:
        service.change_status(user_id, new_status)
    except ValueError as error:
        raise HTTPException(409, str(error)) from error
