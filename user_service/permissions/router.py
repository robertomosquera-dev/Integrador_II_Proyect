
from fastapi import APIRouter, Depends, Query
from security.dependencies import get_current_token, require_access
from .schemas import PermissionResponse, FindPermission
from .service import PermissionService
from .dependencies import get_permission_service
from typing import Annotated

router = APIRouter(
    tags=["Permisos"],
    dependencies=[Depends(get_current_token)],
)

permissionServiceDp = Annotated[
    PermissionService,
    Depends(get_permission_service)
]

@router.get(
    "",
    response_model=PermissionResponse,
    dependencies=[Depends(require_access("admin", "permissions.read"))],
)
def get_by_name(
        name:str,
        service:permissionServiceDp
) -> PermissionResponse:
    permissions = service.get_by_name(name)
    return PermissionResponse.model_validate(permissions)

@router.get(
    "/",
    response_model=list[PermissionResponse],
    dependencies=[Depends(require_access("admin", "permissions.read"))],
)
def all_permission(
    service: permissionServiceDp ,
    permission: list[str] = Query(),
):
    return [
        PermissionResponse.model_validate(item)
        for item in service.get_all(permission)
    ]



