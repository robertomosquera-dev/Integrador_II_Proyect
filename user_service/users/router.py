from fastapi import APIRouter, Depends
from .dependencies import get_user_service
from .service import UserService
from typing import Annotated

router = APIRouter()

userServiceDp = Annotated[UserService, Depends(get_user_service)]
