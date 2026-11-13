from fastapi import APIRouter, Depends
from .schemas import PermissionResponse, FindPermission
from .service import PermissionService
from .dependencies import get_permission_service
from typing import Annotated

router = APIRouter()

permissionServiceDp = Annotated[
    PermissionService,
    Depends(get_permission_service)
]

@router.get("",response_model=PermissionResponse)
def get_by_name(
        name:str,
        service:permissionServiceDp
) -> PermissionResponse:
    permissions = service.get_by_name(name)
    return PermissionResponse.model_validate(permissions)

@router.get("/",response_model=list[PermissionResponse])
def all_permission(
        request:FindPermission,
        service:permissionServiceDp
) -> list[PermissionResponse]:
    permissions = service.get_all(request.permission)
    return [
        PermissionResponse.model_validate(permission)
        for permission in permissions
    ]



