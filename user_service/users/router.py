from fastapi import APIRouter, Depends,status,Request

from security.dependencies import get_current_token, require_access
from security.schemas import AccessTokenPayload
from .dependencies import get_user_service
from .models import UserStatus
from .schemas import UserResponse, UserUpdate
from .service import UserService
from typing import Annotated

router = APIRouter(tags=["Usuarios"],dependencies=[Depends(get_current_token)])
userServiceDp = Annotated[UserService, Depends(get_user_service)]

@router.get(
    "/me",
    status_code=status.HTTP_200_OK,
    response_model=UserResponse,
    dependencies=[Depends(require_access("user", "users.read"))],
)
def get_me(
        service:userServiceDp,
        request: Request,
)->UserResponse:
    principal: AccessTokenPayload = request.state.principal
    user = service.get_user_by_id(principal.subject_id)
    return UserResponse.model_validate(user)

@router.patch(
    "/update",
    response_model=UserResponse,
    status_code=status.HTTP_200_OK,
    dependencies=[Depends(require_access("user", "users.update"))],
)
def update_user(
        service:userServiceDp,
        data: UserUpdate,
        request : Request
) -> UserResponse:
    principal : AccessTokenPayload = request.state.principal
    user = service.update_user(data, principal.subject_id)
    return UserResponse.model_validate(user)

@router.patch(
    "/change-status",
    status_code=status.HTTP_204_NO_CONTENT,
    dependencies=[Depends(require_access("user", "users.status.update"))],
)
def change_status(
        new_status: UserStatus,
        service:userServiceDp,
        request: Request,
)->None:
    principal: AccessTokenPayload = request.state.principal
    service.change_status(principal.subject_id, new_status)
