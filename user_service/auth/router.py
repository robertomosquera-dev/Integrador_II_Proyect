import base64
import hashlib
import json
from typing import Annotated

from cryptography.hazmat.primitives import serialization
from cryptography.hazmat.primitives.asymmetric import rsa
from fastapi import APIRouter, Depends, File, Form, HTTPException, status
from pydantic import ValidationError

from admins.schemas import AdminRequest, AdminResponse
from security.dependencies import get_current_token, require_access
from security.keys import load_public_key
from security.tokens import ALGORITHM
from users.schemas import UserRequest, UserResponse

from .dependencies import get_auth_service
from .exceptions import AuthenticationError
from .schemas import JWKSResponse, LoginRequest, LoginResponse, PublicJWK
from .service import AuthService


router = APIRouter(tags=["Autenticación"])
jwks_router = APIRouter(tags=["Autenticación"])
AuthServiceDep = Annotated[AuthService, Depends(get_auth_service)]


def _base64url_uint(value: int) -> str:
    raw = value.to_bytes((value.bit_length() + 7) // 8, "big")
    return base64.urlsafe_b64encode(raw).rstrip(b"=").decode("ascii")


@jwks_router.get("/.well-known/jwks.json", response_model=JWKSResponse)
def get_jwks() -> JWKSResponse:
    public_key = serialization.load_pem_public_key(load_public_key().encode("utf-8"))
    if not isinstance(public_key, rsa.RSAPublicKey):
        raise ValueError("La clave pública configurada no es RSA")

    numbers = public_key.public_numbers()
    n = _base64url_uint(numbers.n)
    e = _base64url_uint(numbers.e)
    thumbprint = json.dumps(
        {"e": e, "kty": "RSA", "n": n},
        sort_keys=True,
        separators=(",", ":"),
    ).encode("utf-8")
    kid = base64.urlsafe_b64encode(hashlib.sha256(thumbprint).digest()).rstrip(b"=").decode("ascii")

    return JWKSResponse(keys=[PublicJWK(kid=kid, alg=ALGORITHM, n=n, e=e)])


@router.post(
    "/register/admin",
    response_model=AdminResponse,
    status_code=status.HTTP_201_CREATED,
    dependencies=[
        Depends(get_current_token),
        Depends(require_access("admin", "admins.create")),
    ],
)
def register_admin(
    request: AdminRequest,
    service: AuthServiceDep,
) -> AdminResponse:
    return service.register_admin(request)



#Falta logica aqui
@router.post(
    "/register/user",
    response_model=UserResponse,
    status_code=status.HTTP_201_CREATED,
)
def register_user(
    request: Annotated[str, Form(description="Datos del usuario en JSON")],
    face: Annotated[bytes, File()],
    face_video: Annotated[bytes, File()],
    service: AuthServiceDep,
) -> UserResponse:
    try:
        user_data = UserRequest.model_validate_json(request)
    except ValidationError as exc:
        raise HTTPException(
            status_code=status.HTTP_422_UNPROCESSABLE_CONTENT,
            detail=exc.errors(include_context=False),
        ) from exc

    user = service.register_user(user_data, face, face_video)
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
