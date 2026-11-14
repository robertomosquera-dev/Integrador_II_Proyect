from typing import Annotated
from uuid import UUID

from fastapi import APIRouter, Depends, HTTPException, Request, status

from security.dependencies import get_current_token
from security.schemas import AccessTokenPayload
from users.dependencies import get_user_service
from users.models import UserStatus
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


@router.get(
    "/{admin_id}",
    response_model=AdminResponse,
    status_code=status.HTTP_200_OK,
)
def get_admin_by_id(admin_id: UUID, service: AdminServiceDep) -> AdminResponse:
    return service.get_admin_by_id(admin_id)


@router.patch(
    "/update/{admin_id}",
    response_model=AdminResponse,
    status_code=status.HTTP_200_OK,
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
)
def change_user_status(
    user_id: UUID,
    new_status: UserStatus,
    service: UserServiceDep,
    request: Request,
) -> None:
    principal: AccessTokenPayload = request.state.principal
    if principal.principal_type != "admin":
        raise HTTPException(status_code=403, detail="Solo un administrador puede cambiar este estado")
    service.change_status(user_id, new_status)
