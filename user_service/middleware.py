import logging
from fastapi import Request
from fastapi.responses import JSONResponse

from exception_handlers import ExceptionHandlers, ErrorResponse

log = logging.getLogger(__name__)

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
    pass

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
    except Exception:
        log.exception("Error inesperado al procesar la petición")

        response = ErrorResponse(
            code=500,
            message="Ocurrió un error interno en el servidor",
        )

        return JSONResponse(
            status_code=500,
            content=response.model_dump(),
        )