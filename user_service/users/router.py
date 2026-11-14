from uuid import UUID
from fastapi import APIRouter, Depends,status,Request,HTTPException

from security.dependencies import get_current_token
from security.schemas import AccessTokenPayload
from .dependencies import get_user_service
from .models import UserStatus
from .schemas import UserResponse, UserUpdate
from .service import UserService
from typing import Annotated

router = APIRouter(tags=["Usuarios"],dependencies=[Depends(get_current_token)])
userServiceDp = Annotated[UserService, Depends(get_user_service)]

@router.get(
    "/{user_id}",
    status_code=status.HTTP_200_OK,
    response_model=UserResponse
)
def user_by_id(
        user_id: UUID,
        service:userServiceDp
)->UserResponse:
    user = service.get_user_by_id(user_id)
    return UserResponse.model_validate(user)

@router.patch(
    "/update",
    response_model=UserResponse,
    status_code=status.HTTP_200_OK,
)
def update_user(
        service:userServiceDp,
        data: UserUpdate,
        request : Request
) -> UserResponse:
    principal : AccessTokenPayload = request.state.principal
    if principal.principal_type != "user":
        raise HTTPException(
            status_code=403,
            detail="Solo puedes modificar tu cuenta"
        )
    user = service.update_user(data, principal.subject_id)
    return UserResponse.model_validate(user)

@router.patch(
    "/change-status",
    status_code=status.HTTP_204_NO_CONTENT
)
def change_status(
        new_status: UserStatus,
        service:userServiceDp,
        request: Request,
)->None:
    principal: AccessTokenPayload = request.state.principal
    if principal.principal_type != "user":
        raise HTTPException(status_code=403, detail="Solo puedes cambiar el estado de tu cuenta")
    service.change_status(principal.subject_id, new_status)
