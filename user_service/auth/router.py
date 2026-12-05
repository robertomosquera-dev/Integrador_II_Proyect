import base64
import hashlib
import json
from datetime import datetime, timezone
from time import time
from typing import Annotated
from uuid import UUID, uuid4, uuid7

from starlette.concurrency import run_in_threadpool

from cache import get_redis, set_cache, list_user_sessions, revoke_user_session, login_locked, login_failed, login_succeeded
from cryptography.hazmat.primitives import serialization
from cryptography.hazmat.primitives.asymmetric import rsa
from fastapi import APIRouter, Depends, File, Form, HTTPException, Response, UploadFile, status
from pydantic import ValidationError
from sqlalchemy.orm import Session
from fastapi.responses import JSONResponse
from .device_change import DeviceChangeService
from .schemas import DeviceChangeRequired, DeviceChangeCodeRequest, DeviceChangeConfirmRequest
from redis.asyncio import Redis
from admins.schemas import AdminRequest, AdminResponse
from security.dependencies import get_current_token, require_access
from security.keys import load_public_key
from security.tokens import ALGORITHM, verify_access_token
from users.schemas import UserRequest, UserResponse
from users.dependencies import get_user_service
from users.models import UserEntity
from users.service import UserService, start_registration_context
from .dependencies import get_auth_service, get_device_change_service
from .exceptions import AuthenticationError
from .schemas import AdminLoginRequest, JWKSResponse, LoginResponse, PublicJWK, UserLoginRequest, SessionJWT
from .service import AuthService
from biometrics.liveness import MAX_BYTES, validate_size
from exception_handlers import ErrorResponse

from .account_client import provision_account
from .schemas import RegistrationActivationRequest, RegistrationResponse, UserLoginResponse

router = APIRouter(tags=["Autenticación"])
jwks_router = APIRouter(tags=["Autenticación"])
AuthServiceDep = Annotated[AuthService, Depends(get_auth_service)]
DeviceChangeServiceDep = Annotated[DeviceChangeService, Depends(get_device_change_service)]
UserServiceDep = Annotated[UserService, Depends(get_user_service)]


BIOMETRIC_ERRORS = {
    403: {"model": ErrorResponse, "description": "Prueba de vida rechazada"},
    413: {"model": ErrorResponse, "description": "Archivo biométrico demasiado grande"},
    503: {"model": ErrorResponse, "description": "Evaluación biométrica no disponible"},
}


def _read_video(upload: UploadFile) -> bytes:
    try:
        data = upload.file.read(MAX_BYTES + 1)
        validate_size(data)
        return data
    finally:
        upload.file.close()


@router.get("/sessions/users", response_model=list[SessionJWT], dependencies=[Depends(get_current_token), Depends(require_access("admin", "users.status.manage"))])
async def get_user_sessions(redis: Annotated[Redis, Depends(get_redis)]) -> list[SessionJWT]:
    return [SessionJWT.model_validate(value) for value in await list_user_sessions(redis)]


@router.delete("/sessions/users/{jti}", status_code=status.HTTP_204_NO_CONTENT, dependencies=[Depends(get_current_token), Depends(require_access("admin", "users.status.manage"))])
async def revoke_session(jti: UUID, redis: Annotated[Redis, Depends(get_redis)]) -> None:
    if not await revoke_user_session(redis, str(jti)):
        raise HTTPException(status_code=status.HTTP_404_NOT_FOUND, detail="Sesión no encontrada")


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



@router.post(
    "/register/user",
    response_model=RegistrationResponse,
    status_code=status.HTTP_201_CREATED,
    responses=BIOMETRIC_ERRORS,
)
def register_user(
    response: Response,
    request: Annotated[str, Form(description="Datos del usuario en JSON")],
    face: Annotated[bytes, File()],
    face_video: Annotated[UploadFile, File(description="MP4 H.264/MPEG-4, 1–10 s, máximo 10 MiB")],
    service: AuthServiceDep,
) -> RegistrationResponse:
    try:
        user_data = UserRequest.model_validate_json(request)
    except ValidationError as exc:
        raise HTTPException(
            status_code=status.HTTP_422_UNPROCESSABLE_CONTENT,
            detail=exc.errors(include_context=False),
        ) from exc
    video = _read_video(face_video)
    user = service.register_user(user_data, face, video)
    response.headers["Cache-Control"] = "no-store"
    return complete_registration(service.user_repository.session, user)


def complete_registration(session: Session, user: UserResponse) -> RegistrationResponse:
    entity = session.get(UserEntity, user.id)
    registration_token, expires_at = start_registration_context(entity)
    # El fallo remoto ocurre después del commit local; no hay transacción distribuida.
    session.commit()
    result = provision_account(user.id, f"{user.names} {user.surnames}", str(user.email))
    return RegistrationResponse(
        **user.model_dump(), accountProvisioningStatus=result,
        registration_token=registration_token, registration_expires_at=expires_at,
    )


@router.patch(
    "/users/{user_id}/verify",
    response_model=UserLoginResponse,
    responses={204: {"description": "Activación sin sesión con el parámetro de consulta legado"},
               409: {"description": "Código o contexto inválido, o activación ya completada"}},
)
async def verify_user(
    user_id: UUID,
    response: Response,
    service: AuthServiceDep,
    redis: Annotated[Redis, Depends(get_redis)],
    request: RegistrationActivationRequest | None = None,
    code: str | None = None,
) -> UserLoginResponse | Response:
    if request is None and code is None:
        raise HTTPException(status_code=422, detail="Se requiere el contexto de registro o el código legado")
    try:
        if request is None:
            await run_in_threadpool(service.user_service.activate_user, user_id, code)
            return Response(status_code=204)
        token, email = await run_in_threadpool(service.activate_registration, user_id, request)
    except ValueError as exc:
        raise HTTPException(status_code=status.HTTP_409_CONFLICT, detail=str(exc)) from exc

    payload = await store_user_session(redis, token)
    await run_in_threadpool(service.user_repository.session.commit)
    provisioning = await run_in_threadpool(provision_account, user_id, payload.names, email)
    response.headers["Cache-Control"] = "no-store"
    return UserLoginResponse(access_token=token, accountProvisioningStatus=provisioning)


async def store_user_session(redis: Redis, token: str):
    payload = verify_access_token(token)
    session = SessionJWT(
        user_id=payload.subject_id,
        full_name=payload.names,
        jti=payload.jti,
        expires_at=datetime.fromtimestamp(payload.exp, timezone.utc),
    )
    await set_cache(redis, key=f"session-{payload.jti}", value=session.model_dump(mode="json"),
                    ttl=max(1, payload.exp - int(time())))
    return payload


@router.post("/users/{user_id}/activation-code", status_code=status.HTTP_204_NO_CONTENT)
def regenerate_activation_code(user_id: UUID, service: UserServiceDep) -> None:
    try:
        service.regenerate_activation_code(user_id)
    except ValueError as exc:
        raise HTTPException(status_code=status.HTTP_409_CONFLICT, detail=str(exc)) from exc

@router.post(
    '/login/face',
    response_model=UserLoginResponse,
    status_code=status.HTTP_200_OK,
    responses={401: {"description": "Identidad, dispositivo o cuenta rechazados"}, **BIOMETRIC_ERRORS},
)
async def login_with_face(
    mac_id : Annotated[str, Form(description="El mac del andrid del usuario")],
    face: Annotated[bytes, File()],
    face_video: Annotated[UploadFile, File(description="MP4 H.264/MPEG-4, 1–10 s, máximo 10 MiB")],
    service: AuthServiceDep,
    redis : Annotated[Redis,Depends(get_redis)]
) -> UserLoginResponse:
    video = await run_in_threadpool(_read_video, face_video)
    user = await run_in_threadpool(service.user_repository.find_by_mac, mac_id)
    user_id = str(user.id) if user is not None else None
    if user_id and await login_locked(redis, user_id):
        raise HTTPException(status_code=429, detail="Inicio de sesión bloqueado temporalmente")
    try:
        jti = uuid4()
        token = await run_in_threadpool(
            service.login_face_user, mac_id, face, video, jti=str(jti)
        )
        if user_id and not await login_succeeded(redis, user_id):
            raise HTTPException(status_code=429, detail="Inicio de sesión bloqueado temporalmente")
        payload = await store_user_session(redis, token)
    except AuthenticationError as exc:
        if user_id:
            await login_failed(redis, user_id)
        raise HTTPException(
            status_code=status.HTTP_401_UNAUTHORIZED,
            detail="No se pudo iniciar sesión",
        ) from exc
    provisioning = await run_in_threadpool(provision_account, UUID(payload.sub), payload.names, str(user.email))
    return UserLoginResponse(access_token=token, accountProvisioningStatus=provisioning)

@router.post(
    "/login/credentials/user",
    response_model=UserLoginResponse,
    responses={202: {"model": DeviceChangeRequired}},
    status_code=status.HTTP_200_OK,
)
async def login_user_with_credentials(
    request: UserLoginRequest,
    service: AuthServiceDep,
    redis: Annotated[Redis, Depends(get_redis)],
) -> UserLoginResponse | JSONResponse:
    user = await run_in_threadpool(service.user_repository.find_by_document, request.document)
    user_id = str(user.id) if user is not None else None
    if user_id and await login_locked(redis, user_id):
        raise HTTPException(status_code=429, detail="Inicio de sesión bloqueado temporalmente")
    try:
        jti = uuid4()
        token = await run_in_threadpool(service.login_user, request, jti=str(jti))
        if user_id and not await login_succeeded(redis, user_id):
            raise HTTPException(status_code=429, detail="Inicio de sesión bloqueado temporalmente")
        if isinstance(token, DeviceChangeRequired):
            return JSONResponse(status_code=202, content=token.model_dump(mode='json'))
        payload = await store_user_session(redis, token)
    except AuthenticationError as exc:
        if user_id:
            await login_failed(redis, user_id)
        raise HTTPException(
            status_code=status.HTTP_401_UNAUTHORIZED,
            detail="Credenciales inválidas o cuenta no disponible",
        ) from exc

    provisioning = await run_in_threadpool(provision_account, UUID(payload.sub), payload.names, str(user.email))
    return UserLoginResponse(access_token=token, accountProvisioningStatus=provisioning)


@router.post(
    "/login/credentials/admin",
    response_model=LoginResponse,
    status_code=status.HTTP_200_OK,
)
def login_admin_with_credentials(
    request: AdminLoginRequest,
    service: AuthServiceDep,
) -> LoginResponse:
    try:
        token = service.login_admin(request)
    except AuthenticationError as exc:
        raise HTTPException(
            status_code=status.HTTP_401_UNAUTHORIZED,
            detail="Credenciales inválidas o cuenta no disponible",
        ) from exc

    return LoginResponse(access_token=token)


@router.post('/device-change/request')
def request_device_change(request: DeviceChangeCodeRequest, service: DeviceChangeServiceDep):
    result = service.request_code(request.temporary_credential)
    return JSONResponse(status_code=result.status_code, content=result.body)


@router.post('/device-change/confirm')
async def confirm_device_change(
    request: DeviceChangeConfirmRequest,
    service: DeviceChangeServiceDep,
    redis: Annotated[Redis, Depends(get_redis)],
):
    result = await run_in_threadpool(service.confirm, request.temporary_credential, request.code)
    if result.user_id is not None:
        for session in await list_user_sessions(redis):
            if (session.get('user_id') == str(result.user_id)
                    and session.get('principal_type', 'user') == 'user'):
                await revoke_user_session(redis, session['jti'])
    # Retornar el error permite guardar los intentos en la transacción existente.
    return JSONResponse(status_code=result.status_code, content=result.body)
