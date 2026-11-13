from typing import Annotated

from fastapi import APIRouter, Depends, File, Form, HTTPException, status

from admins.schemas import AdminRequest, AdminResponse
from users.schemas import UserRequest, UserResponse

from .dependencies import get_auth_service
from .exceptions import AuthenticationError
from .schemas import LoginRequest, LoginResponse
from .service import AuthService


router = APIRouter()
AuthServiceDep = Annotated[AuthService, Depends(get_auth_service)]


@router.post(
    "/register/admin",
    response_model=AdminResponse,
    status_code=status.HTTP_201_CREATED,
)
def register_admin(
    request: AdminRequest,
    service: AuthServiceDep,
) -> AdminResponse:
    return service.register_admin(request)


@router.post(
    "/register/user",
    response_model=UserResponse,
    status_code=status.HTTP_201_CREATED,
)
def register_user(
    request: Annotated[UserRequest, Form()],
    face: Annotated[bytes, File()],
    face_video: Annotated[bytes, File()],
    service: AuthServiceDep,
) -> UserResponse:
    user = service.register_user(request, face, face_video)
    if user is None:
        raise HTTPException(
            status_code=status.HTTP_501_NOT_IMPLEMENTED,
            detail="El registro de usuarios aún no está implementado",
        )
    return user


@router.post(
    "/login/credentials",
    response_model=LoginResponse,
    status_code=status.HTTP_200_OK,
)
def login_with_credentials(
    request: LoginRequest,
    service: AuthServiceDep,
) -> LoginResponse:
    try:
        token = service.login(request)
    except AuthenticationError as exc:
        raise HTTPException(
            status_code=status.HTTP_401_UNAUTHORIZED,
            detail="Credenciales inválidas o cuenta no disponible",
        ) from exc

    return LoginResponse(access_token=token)
