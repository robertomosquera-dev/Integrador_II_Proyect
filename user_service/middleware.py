import logging
import re
from fastapi import Request
from fastapi.responses import JSONResponse
from jwt import InvalidTokenError
from pydantic import ValidationError

from exception_handlers import ExceptionHandlers, ErrorResponse
from security.tokens import verify_access_token
from cache import get_cache

log = logging.getLogger(__name__)


PUBLIC_PATHS = {
    "/.well-known/jwks.json",
    "/auth/login/credentials/user",
    "/auth/login/credentials/admin",
    "/auth/login/face",
    "/auth/register/user",
    "/docs",
    "/docs/oauth2-redirect",
    "/redoc",
    "/openapi.json",
}

def unauthorized_response(message: str) -> JSONResponse:
    error = ErrorResponse(
        code=401,
        message=message,
    )

    return JSONResponse(
        status_code=401,
        content=error.model_dump(),
        headers={"WWW-Authenticate": "Bearer"},
    )

async def handle_token(
        request:Request,
        call_next
):
    if (request.method == 'POST' and request.url.path in {
        '/auth/device-change/request', '/auth/device-change/confirm',
    }) or request.url.path in PUBLIC_PATHS or (
        request.method == "PATCH"
        and re.fullmatch(r"/auth/users/[^/]+/verify", request.url.path)
    ) or (
        request.method == "POST"
        and re.fullmatch(r"/auth/users/[^/]+/activation-code", request.url.path)
    ):
        return await call_next(request)
    if request.url.path.startswith("/internal/notifications/"):
        # This router validates its independent service credential, including pre-login users.
        return await call_next(request)
    authorization = request.headers.get("Authorization","")
    schema , _ , token = authorization.partition(" ")
    token = token.strip()
    if schema.startswith("Bearer ") and not token:
        raise unauthorized_response("Se requiere un token bearer")
    try:
        principal = verify_access_token(token)
    except (InvalidTokenError, ValidationError):
        return unauthorized_response("Token inválido o expirado")
    if principal.principal_type == "user":
        session = await get_cache(request.app.state.redis, f"session-{principal.jti}")
        if session and session.get("is_revoked", False):
            return unauthorized_response("Token revocado")
    request.state.principal = principal
    return await call_next(request)

async def handle_errors(
    request: Request,
    call_next
):
    try:
        return await call_next(request)
    except ExceptionHandlers as e:
        log.error(e)
        error = ErrorResponse(
            code = e.status_code,
            message= str(e)
        )
        return JSONResponse(
            status_code=e.status_code,
            content=error.model_dump()
        )
    except Exception as error:
        log.error("Error interno de petición (%s)", type(error).__name__)

        response = ErrorResponse(
            code=500,
            message="Ocurrió un error interno en el servidor",
        )

        return JSONResponse(
            status_code=500,
            content=response.model_dump(),
        )
