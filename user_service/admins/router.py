from typing import Annotated
from uuid import UUID

from fastapi import APIRouter, Depends, status

from .dependencies import get_admin_service
from .schemas import AdminResponse, AdminUpdate
from .service import AdminService


router = APIRouter()
AdminServiceDep = Annotated[AdminService, Depends(get_admin_service)]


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
