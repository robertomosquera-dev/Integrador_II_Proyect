from uuid import UUID
from fastapi import APIRouter, Depends,status
from .dependencies import get_user_service
from .models import UserStatus
from .schemas import UserResponse, UserUpdate
from .service import UserService
from typing import Annotated

router = APIRouter()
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
    "/update/{user_id}",
    response_model=UserResponse,
    status_code=status.HTTP_200_OK,
)
def update_user_by_id(
        user_id: UUID,
        service:userServiceDp,
        data: UserUpdate
) -> UserResponse:
    user = service.update_user(data, user_id)
    return UserResponse.model_validate(user)

@router.patch(
    "/change-status/{user_id}",
    status_code=status.HTTP_204_NO_CONTENT
)
def change_status(
        user_id: UUID,
        new_status: UserStatus,
        service:userServiceDp
)->None:
    service.change_status(user_id, new_status)